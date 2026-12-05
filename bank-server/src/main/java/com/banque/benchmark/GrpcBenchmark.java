package com.banque.benchmark;

import com.banque.grpc.AccountRequest;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Benchmark séquentiel de {@code GetBalance} : mesure la latence de bout en bout d'un appel gRPC unary côté client.
 *
 * <p>Protocole expérimental (Phase 1 fiabilisée) :
 * <ul>
 *   <li>Ouverture du canal HTTP/2, authentification {@code Login} et appel de vérification hors chronométrage.</li>
 *   <li>Saisie masquée du mot de passe par défaut (jamais stocké dans les fichiers produits, effacé de la mémoire
 *       dès le jeton de session obtenu).</li>
 *   <li>Avant chaque série : phase d'échauffement ({@code --warmup}, défaut 3 000 appels), puis mesure individuelle
 *       de {@code --calls} appels séquentiels (défaut 1 000) avec {@link System#nanoTime()}.</li>
 *   <li>Écriture progressive sur disque après chaque série ({@code samples-*.csv}, {@code summary-*.csv}
 *       et {@code metadata-*.properties}) avec crochet d'arrêt JVM en cas d'interruption (Ctrl+C).</li>
 *   <li>Suivi de l'activité JIT et GC côté client par série pour analyser honnêtement la dérive inter-séries.</li>
 * </ul>
 */
public final class GrpcBenchmark {

    private GrpcBenchmark() {}

    public static void main(String[] args) throws Exception {
        if (BenchmarkConfig.isHelpRequested(args)) {
            System.out.println(BenchmarkConfig.usageText());
            return;
        }

        BenchmarkConfig config;
        try {
            config = BenchmarkConfig.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Erreur de configuration : " + e.getMessage());
            System.exit(2);
            return;
        }

        if (config.passwordPassedOnCli()) {
            System.err.println("[AVERTISSEMENT SÉCURITÉ] Le mot de passe a été passé en argument de ligne de commande.");
            System.err.println("Préférez la saisie masquée : GrpcBenchmark <hote> <identifiant> <scenario> [options]");
        }

        OffsetDateTime campaignStart = OffsetDateTime.now();
        ManagedChannel channel = ManagedChannelBuilder.forAddress(config.host(), config.port())
                .usePlaintext() // Cohérent avec la configuration actuelle du projet ; réseau privé de TP uniquement.
                .build();

        try (CampaignWriter writer = new CampaignWriter(config, campaignStart)) {
            Thread shutdownHook = new Thread(
                    () -> writer.markInterruptedIfRunning("Processus interrompu avant la fin des séries prévues."),
                    "benchmark-shutdown-hook"
            );
            Runtime.getRuntime().addShutdownHook(shutdownHook);

            try {
                // 1. Authentification et vérification d'accès hors chronométrage
                BankServiceGrpc.BankServiceBlockingStub unauthenticated = BankServiceGrpc.newBlockingStub(channel);
                LoginReply session;
                try {
                    session = unauthenticated
                            .withDeadlineAfter(config.deadlineSeconds(), TimeUnit.SECONDS)
                            .login(LoginRequest.newBuilder()
                                    .setUsername(config.username())
                                    .setPassword(config.passwordAsString())
                                    .build());
                } finally {
                    // Le mot de passe en clair n'est plus nécessaire dès la tentative de Login terminée
                    config.clearPassword();
                }

                Metadata headers = new Metadata();
                headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER),
                        "Bearer " + session.getToken());
                BankServiceGrpc.BankServiceBlockingStub stub = unauthenticated
                        .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
                AccountRequest request = AccountRequest.newBuilder()
                        .setAccountId(config.accountId())
                        .build();

                // Vérifie avant la mesure que le compte de test existe et appartient bien à l'utilisateur connecté
                callGetBalance(stub, request, config.deadlineSeconds());

                printBanner(config, writer, session.getUsername());

                double[] runMeansNs = new double[config.runs()];

                // 2. Exécution des séries avec sauvegarde progressive à chaque série terminée
                for (int run = 1; run <= config.runs(); run++) {
                    for (int i = 0; i < config.warmupCalls(); i++) {
                        callGetBalance(stub, request, config.deadlineSeconds());
                    }

                    CampaignWriter.JvmSnapshot jvmBefore = CampaignWriter.JvmSnapshot.capture();
                    OffsetDateTime runStartedAt = OffsetDateTime.now();
                    long[] latencies = new long[config.callsPerRun()];

                    long batchStart = System.nanoTime();
                    for (int i = 0; i < config.callsPerRun(); i++) {
                        long callStart = System.nanoTime();
                        callGetBalance(stub, request, config.deadlineSeconds());
                        latencies[i] = System.nanoTime() - callStart;
                    }
                    long batchElapsed = System.nanoTime() - batchStart;
                    OffsetDateTime runFinishedAt = OffsetDateTime.now();
                    CampaignWriter.JvmSnapshot jvmAfter = CampaignWriter.JvmSnapshot.capture();

                    BenchmarkStats stats = BenchmarkStats.fromNanoseconds(latencies);
                    runMeansNs[run - 1] = stats.meanNs();

                    writer.recordCompletedRun(
                            run, runStartedAt, runFinishedAt,
                            latencies, batchElapsed, stats,
                            jvmBefore, jvmAfter
                    );

                    double totalMs = batchElapsed / 1_000_000.0;
                    double serialCallsPerSecond = config.callsPerRun() / (batchElapsed / 1_000_000_000.0);
                    long jitDelta = (jvmBefore.jitCompilationTimeMs() >= 0 && jvmAfter.jitCompilationTimeMs() >= 0)
                            ? Math.max(0L, jvmAfter.jitCompilationTimeMs() - jvmBefore.jitCompilationTimeMs())
                            : -1L;
                    long gcDelta = Math.max(0L, jvmAfter.gcTimeMs() - jvmBefore.gcTimeMs());

                    System.out.printf(Locale.ROOT,
                            "Série %d/%d | total %.2f ms | moy %.4f ms | méd %.4f ms | p95 %.4f ms | min %.4f ms | max %.4f ms | écart-type %.4f ms (CV %.1f%%) | %.2f appels/s | JIT +%d ms, GC +%d ms%n",
                            run, config.runs(), totalMs,
                            stats.meanMs(), stats.medianMs(), stats.p95Ms(),
                            stats.minMs(), stats.maxMs(),
                            stats.stdDevMs(), stats.cvPercent(),
                            serialCallsPerSecond, jitDelta, gcDelta);
                }

                BenchmarkStats interRun = BenchmarkStats.acrossRunMeans(runMeansNs);
                writer.markCompleted(interRun);

                System.out.println("\n--- Synthèse inter-séries (" + config.runs() + " séries de "
                        + config.callsPerRun() + " appels mesurés) ---");
                System.out.printf(Locale.ROOT,
                        "Moyenne des moyennes : %.4f ms | Médiane : %.4f ms | Min série : %.4f ms | Max série : %.4f ms | Écart-type inter-séries : %.4f ms (CV %.1f%%)%n",
                        interRun.meanMs(), interRun.medianMs(),
                        interRun.minMs(), interRun.maxMs(),
                        interRun.stdDevMs(), interRun.cvPercent());
                System.out.println("Campagne terminée et enregistrée sous l'identifiant : " + writer.campaignId());

            } catch (StatusRuntimeException e) {
                String detail = "gRPC " + e.getStatus().getCode()
                        + (e.getStatus().getDescription() != null ? " : " + e.getStatus().getDescription() : "")
                        + " (séries complétées : " + writer.completedRuns() + "/" + config.runs() + ")";
                writer.markFailed(detail);
                System.err.println("\nÉchec gRPC pendant la campagne : " + detail);
                System.err.println("Vérifiez l'hôte, le port, les identifiants, l'accès au compte "
                        + config.accountId() + " et le pare-feu.");
                System.err.println("Les séries déjà terminées ont été préservées dans : "
                        + writer.summaryFile().toAbsolutePath());
                throw e;
            } catch (RuntimeException | Error e) {
                writer.markFailed(e.getClass().getSimpleName() + ": " + e.getMessage());
                throw e;
            } finally {
                try {
                    Runtime.getRuntime().removeShutdownHook(shutdownHook);
                } catch (IllegalStateException ignored) {
                    // La JVM est déjà en cours d'arrêt : le crochet s'exécute normalement.
                }
            }
        } finally {
            config.clearPassword();
            channel.shutdown();
            if (!channel.awaitTermination(5, TimeUnit.SECONDS)) {
                channel.shutdownNow();
            }
        }
    }

    private static void callGetBalance(
            BankServiceGrpc.BankServiceBlockingStub stub,
            AccountRequest request,
            int deadlineSeconds
    ) {
        stub.withDeadlineAfter(deadlineSeconds, TimeUnit.SECONDS).getBalance(request);
    }

    private static void printBanner(BenchmarkConfig config, CampaignWriter writer, String authenticatedUser) {
        System.out.println("=== DAOBANK / BENCHMARK gRPC (Phase 1) ===");
        System.out.println("ID campagne      : " + writer.campaignId());
        System.out.println("Scénario         : " + config.scenario());
        System.out.println("Serveur          : " + config.host() + ":" + config.port()
                + " (état déclaré : " + config.serverState() + ")");
        System.out.println("Utilisateur      : " + authenticatedUser);
        System.out.println("Client OS        : " + writer.clientOs());
        System.out.println("Java client      : " + writer.clientJavaVersion());
        System.out.println("RPC mesuré       : GetBalance(" + config.accountId() + ") [deadline "
                + config.deadlineSeconds() + " s]");
        System.out.println("Échauffement     : " + config.warmupCalls() + " appels avant chaque série");
        System.out.println("Mesure           : " + config.runs() + " séries de "
                + config.callsPerRun() + " appels séquentiels ("
                + ((long) config.runs() * config.callsPerRun()) + " appels mesurés au total)");
        System.out.println("CSV échantillons : " + writer.samplesFile().toAbsolutePath());
        System.out.println("CSV synthèse     : " + writer.summaryFile().toAbsolutePath());
        System.out.println("Métadonnées      : " + writer.metadataFile().toAbsolutePath());
        System.out.println();
    }
}
