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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Benchmark séquentiel de GetBalance : mesure la latence de bout en bout d'un appel gRPC. */
public final class GrpcBenchmark {
    private static final int PORT = 50051;
    private static final int WARMUP_CALLS = 3_000;
    private static final int CALLS_PER_RUN = 1_000;
    private static final int RUNS = 5;
    private static final String ACCOUNT_ID = "ACC0001";

    private GrpcBenchmark() {}

    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 5) {
            System.out.println("Usage : GrpcBenchmark <hote_serveur> <identifiant> <mot_de_passe> <scenario> [dossier_sortie]");
            System.out.println("Exemple local : GrpcBenchmark localhost admin motdepasse local-ubuntu");
            System.out.println("Exemple Wi-Fi : GrpcBenchmark 192.168.1.20 admin motdepasse wifi-ubuntu-vers-windows");
            System.out.println("Le scénario doit identifier clairement la configuration testée.");
            return;
        }

        String host = args[0];
        String username = args[1];
        String password = args[2];
        String scenario = args[3].replaceAll("[^a-zA-Z0-9._-]", "_");
        Path outputDirectory = args.length == 5 ? Path.of(args[4]) : Path.of("benchmark-results");
        Files.createDirectories(outputDirectory);

        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path samplesFile = outputDirectory.resolve("samples-" + scenario + "-" + timestamp + ".csv");
        Path summaryFile = outputDirectory.resolve("summary-" + scenario + "-" + timestamp + ".csv");

        ManagedChannel channel = ManagedChannelBuilder.forAddress(host, PORT)
                .usePlaintext() // Cohérent avec la configuration actuelle du projet ; réseau de confiance uniquement.
                .build();

        try {
            // L'authentification et l'établissement du canal sont volontairement hors chronométrage.
            BankServiceGrpc.BankServiceBlockingStub unauthenticated = BankServiceGrpc.newBlockingStub(channel);
            LoginReply session = unauthenticated.login(LoginRequest.newBuilder()
                    .setUsername(username)
                    .setPassword(password)
                    .build());

            Metadata headers = new Metadata();
            headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER),
                    "Bearer " + session.getToken());
            BankServiceGrpc.BankServiceBlockingStub stub = unauthenticated
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
            AccountRequest request = AccountRequest.newBuilder().setAccountId(ACCOUNT_ID).build();

            // Vérifie avant la mesure que le compte est accessible et que les appels peuvent réussir.
            stub.getBalance(request);

            String clientOs = System.getProperty("os.name") + " " + System.getProperty("os.version");
            String javaVersion = System.getProperty("java.version");
            System.out.println("=== DAOBANK / BENCHMARK gRPC ===");
            System.out.println("Scénario       : " + scenario);
            System.out.println("Serveur        : " + host + ":" + PORT);
            System.out.println("Utilisateur    : " + session.getUsername());
            System.out.println("Client OS      : " + clientOs);
            System.out.println("Java           : " + javaVersion);
            System.out.println("RPC mesuré     : GetBalance(" + ACCOUNT_ID + ")");
            System.out.println("Échauffement   : " + WARMUP_CALLS + " appels avant chaque série");
            System.out.println("Mesure         : " + RUNS + " séries de " + CALLS_PER_RUN + " appels séquentiels");
            System.out.println("CSV échantillons : " + samplesFile.toAbsolutePath());
            System.out.println("CSV synthèse     : " + summaryFile.toAbsolutePath());

            StringBuilder samplesCsv = new StringBuilder(
                    "scenario,server_host,client_os,java_version,run,request_index,latency_ns\n");
            StringBuilder summaryCsv = new StringBuilder(
                    "scenario,server_host,client_os,java_version,run,calls,total_ms,mean_ms,median_ms,p95_ms,min_ms,max_ms,serial_calls_per_second\n");

            for (int run = 1; run <= RUNS; run++) {
                for (int i = 0; i < WARMUP_CALLS; i++) {
                    stub.getBalance(request);
                }

                long[] latencies = new long[CALLS_PER_RUN];
                long batchStart = System.nanoTime();
                for (int i = 0; i < CALLS_PER_RUN; i++) {
                    long callStart = System.nanoTime();
                    stub.getBalance(request);
                    latencies[i] = System.nanoTime() - callStart;
                }
                long batchElapsed = System.nanoTime() - batchStart;

                Stats stats = Stats.from(latencies);
                double totalMs = batchElapsed / 1_000_000.0;
                double serialCallsPerSecond = CALLS_PER_RUN / (batchElapsed / 1_000_000_000.0);

                for (int i = 0; i < latencies.length; i++) {
                    samplesCsv.append(csv(scenario)).append(',')
                            .append(csv(host)).append(',')
                            .append(csv(clientOs)).append(',')
                            .append(csv(javaVersion)).append(',')
                            .append(run).append(',').append(i + 1).append(',')
                            .append(latencies[i]).append('\n');
                }

                summaryCsv.append(csv(scenario)).append(',')
                        .append(csv(host)).append(',').append(csv(clientOs)).append(',')
                        .append(csv(javaVersion)).append(',').append(run).append(',')
                        .append(CALLS_PER_RUN).append(',')
                        .append(decimal(totalMs)).append(',')
                        .append(decimal(stats.meanNs / 1_000_000.0)).append(',')
                        .append(decimal(stats.medianNs / 1_000_000.0)).append(',')
                        .append(decimal(stats.p95Ns / 1_000_000.0)).append(',')
                        .append(decimal(stats.minNs / 1_000_000.0)).append(',')
                        .append(decimal(stats.maxNs / 1_000_000.0)).append(',')
                        .append(decimal(serialCallsPerSecond)).append('\n');

                System.out.printf(Locale.ROOT,
                        "Série %d/%d | total %.2f ms | moyenne %.4f ms | médiane %.4f ms | p95 %.4f ms | min %.4f ms | max %.4f ms | %.2f appels/s%n",
                        run, RUNS, totalMs, stats.meanNs / 1_000_000.0,
                        stats.medianNs / 1_000_000.0, stats.p95Ns / 1_000_000.0,
                        stats.minNs / 1_000_000.0, stats.maxNs / 1_000_000.0,
                        serialCallsPerSecond);
            }

            Files.writeString(samplesFile, samplesCsv);
            Files.writeString(summaryFile, summaryCsv);
            System.out.println("\nBenchmark terminé. Chaque série contient exactement 1 000 appels mesurés.");
        } catch (StatusRuntimeException e) {
            System.err.println("Échec gRPC : " + e.getStatus());
            System.err.println("Vérifie l'hôte, le port, les identifiants, le compte ACC0001 et le pare-feu.");
            throw e;
        } finally {
            channel.shutdown();
            if (!channel.awaitTermination(5, TimeUnit.SECONDS)) {
                channel.shutdownNow();
            }
        }
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    private static String csv(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private record Stats(long minNs, long maxNs, double meanNs,
                         double medianNs, long p95Ns) {
        private static Stats from(long[] values) {
            long[] sorted = values.clone();
            Arrays.sort(sorted);
            long sum = 0;
            for (long value : values) sum += value;
            double median = (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2.0;
            int p95Index = (int) Math.ceil(0.95 * sorted.length) - 1;
            return new Stats(sorted[0], sorted[sorted.length - 1],
                    (double) sum / values.length, median, sorted[p95Index]);
        }
    }
}
