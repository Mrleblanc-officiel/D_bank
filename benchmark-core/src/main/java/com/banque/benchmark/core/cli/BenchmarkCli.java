package com.banque.benchmark.core.cli;

import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.runner.BenchmarkProgressListener;
import com.banque.benchmark.core.runner.BenchmarkRunner;
import com.banque.benchmark.core.runner.CancellationToken;
import com.banque.benchmark.core.stats.LatencyStats;
import io.grpc.StatusRuntimeException;

import java.util.Locale;

/**
 * Point d'entrée en ligne de commande du moteur {@code benchmark-core} (utilisable sans aucune interface graphique).
 */
public final class BenchmarkCli {

    private BenchmarkCli() {}

    public static void main(String[] args) throws Exception {
        if (BenchmarkConfig.isHelpRequested(args)) {
            System.out.println(BenchmarkConfig.usageText());
            return;
        }

        BenchmarkConfig config;
        try {
            config = BenchmarkConfig.parseCli(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Erreur de configuration : " + e.getMessage());
            System.exit(2);
            return;
        }

        if (config.passwordPassedOnCli()) {
            System.err.println("[AVERTISSEMENT SÉCURITÉ] Le mot de passe a été passé en argument de ligne de commande.");
            System.err.println("Préférez la saisie masquée : BenchmarkCli <hote> <identifiant> <scenario> [options]");
        }

        BenchmarkRunner runner = new BenchmarkRunner();
        BenchmarkProgressListener consoleListener = new BenchmarkProgressListener() {
            @Override
            public void onCampaignStarted(CampaignMetadata m, String authenticatedUser) {
                System.out.println("=== DAOBANK / BENCHMARK gRPC (benchmark-core) ===");
                System.out.println("ID campagne      : " + m.campaignId());
                System.out.println("Scénario         : " + m.scenario());
                System.out.println("Mode de mesure   : " + m.measurementMode()
                        + " (latence séquentielle, 1 appel en vol à la fois)");
                System.out.println("Serveur          : " + m.serverHost() + ":" + m.serverPort()
                        + " (état déclaré : " + m.serverStateDeclared() + ")");
                System.out.println("Utilisateur      : " + authenticatedUser);
                System.out.println("Client OS        : " + m.clientOs() + " (" + m.clientArch()
                        + ", " + m.clientCpuCores() + " cœurs)");
                System.out.println("Java client      : " + m.clientJavaVersion() + " — " + m.clientJvm());
                System.out.println("RPC mesuré       : " + m.rpcMethod()
                        + (m.accountId().isEmpty() ? "" : " (compte " + m.accountId() + ")")
                        + " [deadline " + m.deadlineSeconds() + " s]");
                System.out.println("Échauffement     : " + m.warmupCallsPerRun() + " appels avant chaque série");
                System.out.println("Mesure           : " + m.plannedRuns() + " séries de "
                        + m.measuredCallsPerRun() + " appels séquentiels ("
                        + ((long) m.plannedRuns() * m.measuredCallsPerRun()) + " appels mesurés)");
                System.out.println("Dossier sortie   : " + config.outputDirectory().toAbsolutePath());
                System.out.println();
            }

            @Override
            public void onSeriesCompleted(SeriesResult s) {
                System.out.printf(Locale.ROOT,
                        "Série %d/%d | total %.2f ms | moy %.4f ms | méd %.4f ms | p95 %.4f ms | min %.4f ms | max %.4f ms | écart-type %.4f ms (CV %.1f%%) | %.2f appels/s séq. | JIT +%d ms, GC +%d ms%n",
                        s.runIndex(), config.runs(), s.totalMs(),
                        s.meanMs(), s.medianMs(), s.p95Ms(),
                        s.minMs(), s.maxMs(),
                        s.stdDevMs(), s.cvPercent(),
                        s.serialCallsPerSecond(),
                        s.clientJitTimeMsDelta(), s.clientGcTimeMsDelta());
            }

            @Override
            public void onCampaignFinished(CampaignReport report) {
                report.interRunSummary().ifPresent(sum -> {
                    System.out.println("\n--- Synthèse inter-séries (" + sum.runCount() + " séries achevées) ---");
                    System.out.printf(Locale.ROOT,
                            "Moyenne des moyennes : %.4f ms | Médiane : %.4f ms | Min série : %.4f ms | Max série : %.4f ms | Écart-type inter-séries : %.4f ms (CV %.1f%%) | Dérive S1->S%d : %.1f%%%n",
                            sum.meanOfMeansMs(), sum.medianOfMeansMs(),
                            sum.minRunMeanMs(), sum.maxRunMeanMs(),
                            sum.stdDevAcrossRunsMs(), sum.cvAcrossRunsPercent(),
                            sum.runCount(), sum.firstToLastDriftPercent());
                });
                System.out.println("Statut final     : " + report.metadata().status());
                System.out.println("CSV échantillons : " + report.samplesFile().toAbsolutePath());
                System.out.println("CSV synthèse     : " + report.summaryFile().toAbsolutePath());
                System.out.println("Métadonnées      : " + report.metadataFile().toAbsolutePath());
            }

            @Override
            public void onCampaignError(String errorMessage, Throwable exception) {
                System.err.println("\nÉchec pendant la campagne : " + errorMessage);
                if (exception instanceof StatusRuntimeException) {
                    System.err.println("Vérifiez l'hôte, le port, les identifiants, l'accès au compte "
                            + config.accountId() + " et le pare-feu.");
                }
            }
        };

        runner.execute(config, consoleListener, new CancellationToken());
    }
}
