package com.banque.benchmark.core.runner;

import com.banque.benchmark.core.client.BenchmarkConnection;
import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.io.CampaignCsvWriter;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.JvmObservation;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.runner.BenchmarkProgressListener.Phase;
import com.banque.benchmark.core.runner.BenchmarkProgressListener.ProgressSnapshot;
import com.banque.benchmark.core.stats.LatencyStats;
import io.grpc.StatusRuntimeException;

import java.io.IOException;
import java.time.OffsetDateTime;

/**
 * Exécuteur réutilisable d'une campagne de benchmark séquentiel gRPC.
 *
 * <p>Garanties d'ingénierie et de validité scientifique :
 * <ul>
 *   <li>Aucune dépendance à JavaFX : notifications émises via {@link BenchmarkProgressListener} avec pas
 *       d'échantillonnage borné (jamais de surcoût d'allocation à chaque appel pendant le chronométrage).</li>
 *   <li>En dehors de la boucle chronométrée : ouverture du canal, authentification {@code Login}, effacement du mot
 *       de passe et appel de pré-vérification.</li>
 *   <li>Écriture progressive sur disque après chaque série et crochet d'arrêt JVM en cas d'arrêt brutal.</li>
 *   <li>Annulation coopérative via {@link CancellationToken} : préserve toutes les séries déjà complétées.</li>
 * </ul>
 */
public final class BenchmarkRunner {

    private static final int PROGRESS_NOTIFICATION_STEP = 100;

    public CampaignReport execute(BenchmarkConfig config) throws IOException {
        return execute(config, BenchmarkProgressListener.NO_OP, new CancellationToken());
    }

    public CampaignReport execute(
            BenchmarkConfig config,
            BenchmarkProgressListener listener,
            CancellationToken cancellationToken
    ) throws IOException {
        BenchmarkProgressListener safeListener = listener == null ? BenchmarkProgressListener.NO_OP : listener;
        CancellationToken token = cancellationToken == null ? new CancellationToken() : cancellationToken;

        OffsetDateTime campaignStart = OffsetDateTime.now();
        long wallStartNs = System.nanoTime();
        long totalPlannedOverall = config.totalPlannedCallsIncludingWarmup();
        long completedOverall = 0L;

        try (CampaignCsvWriter writer = new CampaignCsvWriter(config, campaignStart)) {
            Thread shutdownHook = new Thread(
                    () -> writer.markInterruptedIfRunning("Processus interrompu avant la fin des séries prévues."),
                    "daobank-benchmark-shutdown-hook"
            );
            Runtime.getRuntime().addShutdownHook(shutdownHook);

            try {
                safeListener.onProgress(new ProgressSnapshot(
                        Phase.CONNEXION, 0, config.runs(), 0, 1, 0L, totalPlannedOverall, elapsedMs(wallStartNs)));

                try (BenchmarkConnection connection = BenchmarkConnection.connectAndVerify(config)) {
                    safeListener.onCampaignStarted(writer.buildMetadata(), connection.authenticatedUsername());

                    for (int run = 1; run <= config.runs(); run++) {
                        if (token.isCancelled() || Thread.currentThread().isInterrupted()) {
                            return cancelAndReturn(writer, safeListener, totalPlannedOverall, completedOverall, wallStartNs);
                        }

                        // 1. Phase d'échauffement avant la série (hors chronométrage statistique)
                        int warmup = config.warmupCalls();
                        for (int i = 0; i < warmup; i++) {
                            if ((i & 63) == 0 && (token.isCancelled() || Thread.currentThread().isInterrupted())) {
                                return cancelAndReturn(writer, safeListener, totalPlannedOverall, completedOverall, wallStartNs);
                            }
                            connection.invokeConfiguredOperation(config.operation());
                            completedOverall++;
                            if ((i + 1) % PROGRESS_NOTIFICATION_STEP == 0 || (i + 1) == warmup) {
                                safeListener.onProgress(new ProgressSnapshot(
                                        Phase.ECHAUFFEMENT, run, config.runs(),
                                        i + 1, warmup, completedOverall, totalPlannedOverall, elapsedMs(wallStartNs)));
                            }
                        }

                        // 2. Phase de mesure séquentielle chronométrée appel par appel
                        int calls = config.callsPerRun();
                        long[] latenciesNs = new long[calls];
                        JvmObservation jvmBefore = JvmObservation.capture();
                        OffsetDateTime runStartedAt = OffsetDateTime.now();

                        long batchStartNs = System.nanoTime();
                        for (int i = 0; i < calls; i++) {
                            if ((i & 63) == 0 && (token.isCancelled() || Thread.currentThread().isInterrupted())) {
                                return cancelAndReturn(writer, safeListener, totalPlannedOverall, completedOverall, wallStartNs);
                            }
                            long callStart = System.nanoTime();
                            connection.invokeConfiguredOperation(config.operation());
                            latenciesNs[i] = System.nanoTime() - callStart;
                            completedOverall++;

                            // Pour ne pas perturber la mesure avec des allocations d'objets ProgressSnapshot,
                            // on notifie au plus tous les 250 appels (ou en fin de série).
                            if ((i + 1) % 250 == 0 || (i + 1) == calls) {
                                safeListener.onProgress(new ProgressSnapshot(
                                        Phase.MESURE, run, config.runs(),
                                        i + 1, calls, completedOverall, totalPlannedOverall, elapsedMs(wallStartNs)));
                            }
                        }
                        long batchElapsedNs = System.nanoTime() - batchStartNs;
                        OffsetDateTime runFinishedAt = OffsetDateTime.now();
                        JvmObservation jvmAfter = JvmObservation.capture();

                        LatencyStats stats = LatencyStats.fromNanoseconds(latenciesNs);
                        double totalMs = batchElapsedNs / LatencyStats.NS_PER_MS;
                        double serialCallsPerSec = calls / (batchElapsedNs / 1_000_000_000.0);

                        SeriesResult seriesResult = new SeriesResult(
                                run,
                                runStartedAt,
                                runFinishedAt,
                                calls,
                                totalMs,
                                stats.meanMs(),
                                stats.medianMs(),
                                stats.p95Ms(),
                                stats.minMs(),
                                stats.maxMs(),
                                stats.stdDevMs(),
                                stats.cvPercent(),
                                serialCallsPerSec,
                                jvmAfter.gcCountDeltaSince(jvmBefore),
                                jvmAfter.gcTimeDeltaMsSince(jvmBefore),
                                jvmAfter.jitTimeDeltaMsSince(jvmBefore)
                        );

                        writer.recordCompletedRun(seriesResult, latenciesNs);
                        safeListener.onSeriesCompleted(seriesResult);
                    }

                    writer.markCompleted();
                    CampaignReport report = writer.buildReport();
                    safeListener.onProgress(new ProgressSnapshot(
                            Phase.TERMINEE, config.runs(), config.runs(),
                            config.callsPerRun(), config.callsPerRun(),
                            completedOverall, totalPlannedOverall, elapsedMs(wallStartNs)));
                    safeListener.onCampaignFinished(report);
                    return report;
                }
            } catch (StatusRuntimeException e) {
                String detail = "gRPC " + e.getStatus().getCode()
                        + (e.getStatus().getDescription() != null ? " : " + e.getStatus().getDescription() : "")
                        + " (séries complétées : " + writer.completedRuns() + "/" + config.runs() + ")";
                writer.markFailed(detail);
                safeListener.onCampaignError(detail, e);
                throw e;
            } catch (RuntimeException | Error e) {
                String detail = e.getClass().getSimpleName() + ": " + e.getMessage();
                writer.markFailed(detail);
                safeListener.onCampaignError(detail, e);
                throw e;
            } finally {
                config.clearPassword();
                try {
                    Runtime.getRuntime().removeShutdownHook(shutdownHook);
                } catch (IllegalStateException ignored) {
                }
            }
        }
    }

    private static CampaignReport cancelAndReturn(
            CampaignCsvWriter writer,
            BenchmarkProgressListener listener,
            long totalPlannedOverall,
            long completedOverall,
            long wallStartNs
    ) throws IOException {
        writer.markCancelled("Campagne annulée proprement (séries achevées conservées : "
                + writer.completedRuns() + ").");
        CampaignReport partial = writer.buildReport();
        listener.onProgress(new ProgressSnapshot(
                Phase.ANNULEE, writer.completedRuns(), partial.metadata().plannedRuns(),
                0, 0, completedOverall, totalPlannedOverall, elapsedMs(wallStartNs)));
        listener.onCampaignFinished(partial);
        return partial;
    }

    private static long elapsedMs(long wallStartNs) {
        return (System.nanoTime() - wallStartNs) / 1_000_000L;
    }
}
