package com.banque.benchmark.ui.service;

import com.banque.benchmark.core.client.BenchmarkConnection;
import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.io.CampaignCsvReader;
import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.runner.BenchmarkProgressListener;
import com.banque.benchmark.core.runner.BenchmarkRunner;
import com.banque.benchmark.core.runner.CancellationToken;
import com.banque.benchmark.ui.state.StudioState;
import javafx.application.Platform;
import javafx.concurrent.Task;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Service orchestrant l'exécution asynchrone (hors thread JavaFX) des sondes réseau, des campagnes
 * {@link BenchmarkRunner} et du chargement des fichiers CSV sur disque.
 *
 * <p>Garantie d'architecture : les contrôleurs JavaFX ne contiennent aucune logique de chronométrage ni aucun
 * appel gRPC direct ; ils délèguent exclusivement à ce service qui utilise {@link Task} sur des threads démons.
 */
public final class StudioBenchmarkService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final StudioState state;
    private final BenchmarkRunner runner = new BenchmarkRunner();
    private volatile CancellationToken activeCancellationToken;

    public StudioBenchmarkService(StudioState state) {
        this.state = state;
    }

    /**
     * Charge en tâche de fond les campagnes présentes dans le répertoire principal (ainsi que dans le dossier
     * d'archives s'il existe à la racine du projet) afin que l'historique soit immédiatement exploitable.
     */
    public void refreshWorkspaceCampaignsAsync(Consumer<Throwable> onError) {
        Path primaryDir = state.getWorkspaceResultsDirectory();
        Task<List<CampaignReport>> loadTask = new Task<>() {
            @Override
            protected List<CampaignReport> call() throws Exception {
                List<CampaignReport> all = new ArrayList<>();
                if (primaryDir != null && Files.isDirectory(primaryDir)) {
                    all.addAll(CampaignCsvReader.scanDirectory(primaryDir));
                }
                Path archiveDir = Path.of("benchmark-results-archives-avant-correction");
                if (Files.isDirectory(archiveDir)
                        && (primaryDir == null || !archiveDir.toAbsolutePath().equals(primaryDir.toAbsolutePath()))) {
                    all.addAll(CampaignCsvReader.scanDirectory(archiveDir));
                }
                return all;
            }
        };

        loadTask.setOnSucceeded(e -> {
            List<CampaignReport> loaded = loadTask.getValue();
            CampaignReport previousSelection = state.getSelectedCampaign();
            state.campaigns().setAll(loaded);
            if (!loaded.isEmpty()) {
                if (previousSelection == null) {
                    state.setSelectedCampaign(loaded.get(0));
                } else {
                    String prevId = previousSelection.metadata().campaignId();
                    CampaignReport match = loaded.stream()
                            .filter(r -> r.metadata().campaignId().equals(prevId))
                            .findFirst()
                            .orElse(loaded.get(0));
                    state.setSelectedCampaign(match);
                }
            }
        });
        loadTask.setOnFailed(e -> {
            if (onError != null) {
                onError.accept(loadTask.getException());
            }
        });
        startDaemonThread(loadTask, "studio-scan-campaigns");
    }

    /** Importe un fichier {@code summary-*.csv} choisi par l'utilisateur hors du thread JavaFX. */
    public void importSummaryCsvAsync(Path summaryFile, Consumer<CampaignReport> onLoaded, Consumer<Throwable> onError) {
        Task<CampaignReport> task = new Task<>() {
            @Override
            protected CampaignReport call() throws Exception {
                return CampaignCsvReader.loadFromSummaryFile(summaryFile);
            }
        };
        task.setOnSucceeded(e -> {
            CampaignReport report = task.getValue();
            state.upsertCampaign(report);
            state.setSelectedCampaign(report);
            if (onLoaded != null) {
                onLoaded.accept(report);
            }
        });
        task.setOnFailed(e -> {
            if (onError != null) {
                onError.accept(task.getException());
            }
        });
        startDaemonThread(task, "studio-import-csv");
    }

    /** Charge les échantillons bruts d'un fichier {@code samples-*.csv} en tâche de fond pour l'histogramme. */
    public void loadSamplesForHistogramAsync(
            Path samplesFile,
            int filterRunIndex,
            Consumer<long[]> onSuccess,
            Consumer<Throwable> onError
    ) {
        Task<long[]> task = new Task<>() {
            @Override
            protected long[] call() throws Exception {
                return CampaignCsvReader.loadSampleLatenciesNs(samplesFile, filterRunIndex);
            }
        };
        task.setOnSucceeded(e -> onSuccess.accept(task.getValue()));
        task.setOnFailed(e -> {
            if (onError != null) onError.accept(task.getException());
        });
        startDaemonThread(task, "studio-load-samples");
    }

    /** Teste la connexion gRPC, les identifiants et l'accès au compte cible hors du thread JavaFX. */
    public void probeServerAsync(
            String host,
            int port,
            String username,
            char[] password,
            String targetAccountId,
            int deadlineSeconds,
            Consumer<BenchmarkConnection.ProbeResult> onSuccess,
            Consumer<Throwable> onError
    ) {
        char[] passwordCopy = password.clone();
        Task<BenchmarkConnection.ProbeResult> task = new Task<>() {
            @Override
            protected BenchmarkConnection.ProbeResult call() {
                try {
                    return BenchmarkConnection.probe(host, port, username, passwordCopy, targetAccountId, deadlineSeconds);
                } finally {
                    java.util.Arrays.fill(passwordCopy, '\0');
                }
            }
        };
        task.setOnSucceeded(e -> onSuccess.accept(task.getValue()));
        task.setOnFailed(e -> onError.accept(task.getException()));
        startDaemonThread(task, "studio-probe-grpc");
    }

    /**
     * Lance une campagne réelle sur un thread de fond dédié et met à jour l'état observable de l'interface
     * via {@link Platform#runLater(Runnable)}.
     */
    public void startCampaignAsync(BenchmarkConfig config, Runnable onFinishedCallback) {
        if (state.isEngineRunning()) {
            throw new IllegalStateException("Une campagne est déjà en cours d'exécution.");
        }

        CancellationToken token = new CancellationToken();
        this.activeCancellationToken = token;

        state.engineRunningProperty().set(true);
        state.engineStatusLabelProperty().set("Exécution en cours : " + config.scenario());
        state.activePhaseLabelProperty().set("Connexion au serveur " + config.host() + ":" + config.port() + "…");
        state.currentRunProperty().set(0);
        state.totalRunsProperty().set(config.runs());
        state.completedCallsProperty().set(0L);
        state.totalPlannedCallsProperty().set(config.totalPlannedCallsIncludingWarmup());
        state.overallProgressProperty().set(0.0);
        state.elapsedMillisProperty().set(0L);
        state.lastErrorMessageProperty().set("");
        state.liveSeriesResults().clear();
        state.executionJournal().clear();
        appendJournal("Démarrage de la campagne '" + config.scenario() + "' ("
                + config.operation().grpcMethodName() + ", "
                + config.runs() + " séries × " + config.callsPerRun()
                + " appels, échauffement " + config.warmupCalls() + ").");

        Task<CampaignReport> campaignTask = new Task<>() {
            @Override
            protected CampaignReport call() throws Exception {
                BenchmarkProgressListener uiBridge = new BenchmarkProgressListener() {
                    @Override
                    public void onCampaignStarted(CampaignMetadata initialMetadata, String authenticatedUser) {
                        Platform.runLater(() -> {
                            state.activePhaseLabelProperty().set("Authentifié (" + authenticatedUser + ") — Échauffement…");
                            appendJournal("Connecté en tant que '" + authenticatedUser
                                    + "' — ID campagne : " + initialMetadata.campaignId());
                        });
                    }

                    @Override
                    public void onProgress(ProgressSnapshot p) {
                        Platform.runLater(() -> {
                            state.currentRunProperty().set(p.currentRun());
                            state.totalRunsProperty().set(p.totalRuns());
                            state.completedCallsProperty().set(p.completedOverallCalls());
                            state.totalPlannedCallsProperty().set(p.totalPlannedOverallCalls());
                            state.overallProgressProperty().set(p.overallFraction());
                            state.elapsedMillisProperty().set(p.elapsedMillis());
                            state.activePhaseLabelProperty().set(formatPhaseFr(p));
                        });
                    }

                    @Override
                    public void onSeriesCompleted(SeriesResult s) {
                        Platform.runLater(() -> {
                            state.liveSeriesResults().add(s);
                            appendJournal(String.format(Locale.ROOT,
                                    "Série %d/%d validée — moy %.4f ms | méd %.4f ms | p95 %.4f ms | %.1f appels/s séq. (JIT +%d ms)",
                                    s.runIndex(), config.runs(),
                                    s.meanMs(), s.medianMs(), s.p95Ms(),
                                    s.serialCallsPerSecond(), s.clientJitTimeMsDelta()));
                        });
                    }

                    @Override
                    public void onCampaignError(String errorMessage, Throwable exception) {
                        Platform.runLater(() -> {
                            state.lastErrorMessageProperty().set(errorMessage);
                            appendJournal("ERREUR : " + errorMessage);
                        });
                    }
                };
                return runner.execute(config, uiBridge, token);
            }
        };

        campaignTask.setOnSucceeded(e -> {
            CampaignReport report = campaignTask.getValue();
            activeCancellationToken = null;
            state.engineRunningProperty().set(false);
            state.engineStatusLabelProperty().set("Dernière campagne : " + report.metadata().status()
                    + " (" + report.metadata().campaignId() + ")");
            state.activePhaseLabelProperty().set("Statut final : " + report.metadata().status());
            state.upsertCampaign(report);
            state.setSelectedCampaign(report);
            appendJournal("Campagne clôturée avec le statut " + report.metadata().status()
                    + ". Fichiers enregistrés dans " + config.outputDirectory().toAbsolutePath());
            if (onFinishedCallback != null) {
                onFinishedCallback.run();
            }
        });

        campaignTask.setOnFailed(e -> {
            Throwable ex = campaignTask.getException();
            activeCancellationToken = null;
            state.engineRunningProperty().set(false);
            String msg = ex == null ? "Erreur inconnue" : ex.getMessage();
            state.engineStatusLabelProperty().set("Échec de la campagne");
            state.activePhaseLabelProperty().set("Campagne interrompue sur erreur");
            if (state.lastErrorMessageProperty().get().isBlank()) {
                state.lastErrorMessageProperty().set(msg == null ? ex.getClass().getSimpleName() : msg);
            }
            // Recharge le dossier afin d'afficher la campagne partielle (statut ERREUR) dans l'historique
            refreshWorkspaceCampaignsAsync(null);
        });

        startDaemonThread(campaignTask, "studio-benchmark-runner");
    }

    /** Demande l'arrêt coopératif de la campagne en cours (préserve toutes les séries déjà écrites). */
    public void requestCancelActiveCampaign() {
        CancellationToken token = this.activeCancellationToken;
        if (token != null) {
            token.cancel();
            appendJournal("Demande d'annulation envoyée au moteur : arrêt propre dès l'appel en cours terminé…");
        }
    }

    private void appendJournal(String message) {
        String stamped = "[" + LocalTime.now().format(TIME_FMT) + "] " + message;
        if (Platform.isFxApplicationThread()) {
            state.executionJournal().add(stamped);
        } else {
            Platform.runLater(() -> state.executionJournal().add(stamped));
        }
    }

    private static String formatPhaseFr(BenchmarkProgressListener.ProgressSnapshot p) {
        return switch (p.phase()) {
            case CONNEXION -> "Connexion et authentification gRPC…";
            case ECHAUFFEMENT -> "Série " + p.currentRun() + "/" + p.totalRuns()
                    + " — Échauffement (" + p.currentCallInPhase() + " / " + p.totalCallsInPhase() + ")";
            case MESURE -> "Série " + p.currentRun() + "/" + p.totalRuns()
                    + " — Mesure séquentielle (" + p.currentCallInPhase() + " / " + p.totalCallsInPhase() + ")";
            case TERMINEE -> "Campagne terminée (" + p.totalRuns() + " séries enregistrées)";
            case ANNULEE -> "Campagne annulée par l'opérateur (séries achevées conservées)";
            case ERREUR -> "Erreur lors de l'exécution";
        };
    }

    private static void startDaemonThread(Task<?> task, String threadName) {
        Thread t = new Thread(task, threadName);
        t.setDaemon(true);
        t.start();
    }
}
