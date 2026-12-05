package com.banque.benchmark;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.CompilationMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Écriture progressive et traçable des résultats d'une campagne de benchmark.
 *
 * <p>Trois fichiers liés par un identifiant unique {@code <scenario>-<horodatage>} sont produits :
 * <ul>
 *   <li>{@code samples-<id>.csv} : créé dès l'ouverture, enrichi et vidé sur disque ({@code flush()})
 *       à la fin de chaque série.</li>
 *   <li>{@code summary-<id>.csv} : créé dès l'ouverture, une ligne ajoutée et vidée sur disque à la fin de
 *       chaque série (inclut les paramètres d'échauffement, port, compte, écart-type, CV %, deltas JIT et GC).</li>
 *   <li>{@code metadata-<id>.properties} : écrit dès le démarrage avec {@code status=EN_COURS}, puis réécrit à
 *       chaque série achevée et lors de la clôture ({@code TERMINEE}, {@code INTERROMPUE} ou {@code ERREUR}).</li>
 * </ul>
 *
 * <p>Aucun mot de passe ni jeton d'authentification n'est jamais écrit dans ces fichiers.
 */
public final class CampaignWriter implements AutoCloseable {

    public enum Status {
        EN_COURS,
        TERMINEE,
        INTERROMPUE,
        ERREUR
    }

    /** Instantané des compteurs JVM côté client (GC et compilateur JIT) pour mesurer l'activité pendant une série. */
    public record JvmSnapshot(long gcCount, long gcTimeMs, long jitCompilationTimeMs) {
        public static JvmSnapshot capture() {
            long gcCount = 0L;
            long gcTime = 0L;
            for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
                long c = bean.getCollectionCount();
                long t = bean.getCollectionTime();
                if (c > 0) gcCount += c;
                if (t > 0) gcTime += t;
            }
            CompilationMXBean comp = ManagementFactory.getCompilationMXBean();
            long jitTime = (comp != null && comp.isCompilationTimeMonitoringSupported())
                    ? comp.getTotalCompilationTime()
                    : -1L;
            return new JvmSnapshot(gcCount, gcTime, jitTime);
        }
    }

    public static final String SAMPLES_HEADER =
            "campaign_id,scenario,server_host,server_port,account_id,warmup_calls,client_os,java_version,run,request_index,latency_ns";

    public static final String SUMMARY_HEADER =
            "campaign_id,scenario,server_host,server_port,server_state,account_id,warmup_calls,"
                    + "client_os,java_version,run,run_started_at,run_finished_at,calls,total_ms,"
                    + "mean_ms,median_ms,p95_ms,min_ms,max_ms,stddev_ms,cv_percent,serial_calls_per_second,"
                    + "client_gc_count_delta,client_gc_time_ms_delta,client_jit_time_ms_delta";

    private final BenchmarkConfig config;
    private final String campaignId;
    private final OffsetDateTime startedAt;
    private final String clientOs;
    private final String clientArch;
    private final int availableCores;
    private final String clientJavaVersion;
    private final String clientJavaVendor;
    private final String clientJvmName;
    private final String gitCommit;

    private final Path samplesFile;
    private final Path summaryFile;
    private final Path metadataFile;

    private final BufferedWriter samplesWriter;
    private final BufferedWriter summaryWriter;

    private volatile Status status = Status.EN_COURS;
    private volatile int completedRuns = 0;
    private volatile long totalMeasuredCalls = 0L;
    private volatile String errorDetail = "";
    private volatile OffsetDateTime finishedAt;
    private volatile BenchmarkStats interRunMeanStats;
    private boolean closed = false;

    public CampaignWriter(BenchmarkConfig config, OffsetDateTime startedAt) throws IOException {
        this.config = config;
        this.startedAt = startedAt;
        Files.createDirectories(config.outputDirectory());

        String ts = startedAt.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        this.campaignId = config.scenario() + "-" + ts;

        this.clientOs = System.getProperty("os.name", "inconnu") + " " + System.getProperty("os.version", "").trim();
        this.clientArch = System.getProperty("os.arch", "inconnue");
        this.availableCores = Runtime.getRuntime().availableProcessors();
        this.clientJavaVersion = System.getProperty("java.version", "inconnue");
        this.clientJavaVendor = System.getProperty("java.vendor", "inconnu");
        this.clientJvmName = System.getProperty("java.vm.name", "inconnue") + " ("
                + System.getProperty("java.vm.version", "") + ")";
        this.gitCommit = detectGitCommit();

        this.samplesFile = config.outputDirectory().resolve("samples-" + campaignId + ".csv");
        this.summaryFile = config.outputDirectory().resolve("summary-" + campaignId + ".csv");
        this.metadataFile = config.outputDirectory().resolve("metadata-" + campaignId + ".properties");

        this.samplesWriter = Files.newBufferedWriter(samplesFile, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        this.summaryWriter = Files.newBufferedWriter(summaryFile, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);

        samplesWriter.write(SAMPLES_HEADER);
        samplesWriter.newLine();
        samplesWriter.flush();

        summaryWriter.write(SUMMARY_HEADER);
        summaryWriter.newLine();
        summaryWriter.flush();

        writeMetadataSnapshot();
    }

    /**
     * Enregistre immédiatement sur disque les échantillons et la ligne de synthèse d'une série terminée.
     */
    public synchronized void recordCompletedRun(
            int runIndex,
            OffsetDateTime runStartedAt,
            OffsetDateTime runFinishedAt,
            long[] latenciesNs,
            long batchElapsedNs,
            BenchmarkStats stats,
            JvmSnapshot beforeRun,
            JvmSnapshot afterRun
    ) throws IOException {
        if (closed) {
            throw new IllegalStateException("CampaignWriter déjà fermé.");
        }

        for (int i = 0; i < latenciesNs.length; i++) {
            samplesWriter.write(csv(campaignId));
            samplesWriter.write(',');
            samplesWriter.write(csv(config.scenario()));
            samplesWriter.write(',');
            samplesWriter.write(csv(config.host()));
            samplesWriter.write(',');
            samplesWriter.write(Integer.toString(config.port()));
            samplesWriter.write(',');
            samplesWriter.write(csv(config.accountId()));
            samplesWriter.write(',');
            samplesWriter.write(Integer.toString(config.warmupCalls()));
            samplesWriter.write(',');
            samplesWriter.write(csv(clientOs));
            samplesWriter.write(',');
            samplesWriter.write(csv(clientJavaVersion));
            samplesWriter.write(',');
            samplesWriter.write(Integer.toString(runIndex));
            samplesWriter.write(',');
            samplesWriter.write(Integer.toString(i + 1));
            samplesWriter.write(',');
            samplesWriter.write(Long.toString(latenciesNs[i]));
            samplesWriter.newLine();
        }
        samplesWriter.flush();

        double totalMs = batchElapsedNs / 1_000_000.0;
        double serialCallsPerSec = latenciesNs.length / (batchElapsedNs / 1_000_000_000.0);
        long gcCountDelta = Math.max(0L, afterRun.gcCount() - beforeRun.gcCount());
        long gcTimeDelta = Math.max(0L, afterRun.gcTimeMs() - beforeRun.gcTimeMs());
        long jitTimeDelta = (beforeRun.jitCompilationTimeMs() >= 0 && afterRun.jitCompilationTimeMs() >= 0)
                ? Math.max(0L, afterRun.jitCompilationTimeMs() - beforeRun.jitCompilationTimeMs())
                : -1L;

        summaryWriter.write(String.join(",",
                csv(campaignId),
                csv(config.scenario()),
                csv(config.host()),
                Integer.toString(config.port()),
                csv(config.serverState()),
                csv(config.accountId()),
                Integer.toString(config.warmupCalls()),
                csv(clientOs),
                csv(clientJavaVersion),
                Integer.toString(runIndex),
                csv(runStartedAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)),
                csv(runFinishedAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)),
                Integer.toString(latenciesNs.length),
                decimal(totalMs),
                decimal(stats.meanMs()),
                decimal(stats.medianMs()),
                decimal(stats.p95Ms()),
                decimal(stats.minMs()),
                decimal(stats.maxMs()),
                decimal(stats.stdDevMs()),
                decimal(stats.cvPercent()),
                decimal(serialCallsPerSec),
                Long.toString(gcCountDelta),
                Long.toString(gcTimeDelta),
                Long.toString(jitTimeDelta)
        ));
        summaryWriter.newLine();
        summaryWriter.flush();

        completedRuns = runIndex;
        totalMeasuredCalls += latenciesNs.length;
        writeMetadataSnapshot();
    }

    public synchronized void markCompleted(BenchmarkStats interRunMeanStats) throws IOException {
        this.status = Status.TERMINEE;
        this.interRunMeanStats = interRunMeanStats;
        this.finishedAt = OffsetDateTime.now();
        writeMetadataSnapshot();
    }

    public synchronized void markFailed(String reason) throws IOException {
        this.status = Status.ERREUR;
        this.errorDetail = reason == null ? "Erreur inconnue" : reason;
        this.finishedAt = OffsetDateTime.now();
        flushQuietly();
        writeMetadataSnapshot();
    }

    /**
     * Appelé depuis un crochet d'arrêt JVM (Ctrl+C / SIGTERM) si la campagne est encore en cours.
     */
    public synchronized void markInterruptedIfRunning(String reason) {
        if (this.status == Status.EN_COURS) {
            this.status = Status.INTERROMPUE;
            this.errorDetail = reason == null ? "Interruption externe" : reason;
            this.finishedAt = OffsetDateTime.now();
            flushQuietly();
            try {
                writeMetadataSnapshot();
            } catch (IOException ignored) {
                // Rien d'autre à faire pendant l'arrêt de la JVM.
            }
        }
    }

    private void flushQuietly() {
        try {
            if (!closed) {
                samplesWriter.flush();
                summaryWriter.flush();
            }
        } catch (IOException ignored) {
        }
    }

    private void writeMetadataSnapshot() throws IOException {
        StringBuilder sb = new StringBuilder(1024);
        sb.append("# DAOBANK — Métadonnées de campagne de benchmark gRPC\n");
        sb.append("# Fichier généré automatiquement (aucun mot de passe ni jeton n'est enregistré).\n");
        prop(sb, "campaign.id", campaignId);
        prop(sb, "campaign.status", status.name());
        prop(sb, "campaign.started_at", startedAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        prop(sb, "campaign.finished_at",
                finishedAt == null ? "" : finishedAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        prop(sb, "campaign.scenario", config.scenario());
        prop(sb, "campaign.rpc", "BankService/GetBalance");
        prop(sb, "campaign.mode", "sequential-unary");

        prop(sb, "server.host", config.host());
        prop(sb, "server.port", Integer.toString(config.port()));
        prop(sb, "server.state_declared", config.serverState());
        prop(sb, "server.java_version", "non_disponible (aucun RPC d'introspection serveur en Phase 1)");

        prop(sb, "client.username", config.username());
        prop(sb, "client.account_id", config.accountId());
        prop(sb, "client.os", clientOs);
        prop(sb, "client.arch", clientArch);
        prop(sb, "client.cpu_cores", Integer.toString(availableCores));
        prop(sb, "client.java_version", clientJavaVersion);
        prop(sb, "client.java_vendor", clientJavaVendor);
        prop(sb, "client.jvm", clientJvmName);
        prop(sb, "client.git_commit", gitCommit);

        prop(sb, "parameters.warmup_calls_per_run", Integer.toString(config.warmupCalls()));
        prop(sb, "parameters.measured_calls_per_run", Integer.toString(config.callsPerRun()));
        prop(sb, "parameters.planned_runs", Integer.toString(config.runs()));
        prop(sb, "parameters.deadline_seconds", Integer.toString(config.deadlineSeconds()));

        prop(sb, "progress.completed_runs", Integer.toString(completedRuns));
        prop(sb, "progress.total_measured_calls", Long.toString(totalMeasuredCalls));
        prop(sb, "error.detail", errorDetail);

        if (interRunMeanStats != null) {
            prop(sb, "results.mean_of_run_means_ms", decimal(interRunMeanStats.meanMs()));
            prop(sb, "results.median_of_run_means_ms", decimal(interRunMeanStats.medianMs()));
            prop(sb, "results.min_run_mean_ms", decimal(interRunMeanStats.minMs()));
            prop(sb, "results.max_run_mean_ms", decimal(interRunMeanStats.maxMs()));
            prop(sb, "results.inter_run_stddev_ms", decimal(interRunMeanStats.stdDevMs()));
            prop(sb, "results.inter_run_cv_percent", decimal(interRunMeanStats.cvPercent()));
        }

        prop(sb, "files.samples_csv", samplesFile.getFileName().toString());
        prop(sb, "files.summary_csv", summaryFile.getFileName().toString());

        Files.writeString(metadataFile, sb.toString(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    private static void prop(StringBuilder sb, String key, String value) {
        String safe = (value == null ? "" : value)
                .replace("\\", "\\\\")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
        sb.append(key).append('=').append(safe).append('\n');
    }

    private static String detectGitCommit() {
        try {
            Process p = new ProcessBuilder("git", "rev-parse", "--short", "HEAD")
                    .redirectErrorStream(true)
                    .start();
            if (!p.waitFor(2, TimeUnit.SECONDS) || p.exitValue() != 0) {
                return "inconnu";
            }
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line = r.readLine();
                return (line == null || line.isBlank()) ? "inconnu" : line.trim();
            }
        } catch (Exception e) {
            return "inconnu";
        }
    }

    static String decimal(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    static String csv(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    public String campaignId() { return campaignId; }
    public Path samplesFile() { return samplesFile; }
    public Path summaryFile() { return summaryFile; }
    public Path metadataFile() { return metadataFile; }
    public String clientOs() { return clientOs; }
    public String clientJavaVersion() { return clientJavaVersion; }
    public int completedRuns() { return completedRuns; }
    public Status status() { return status; }

    @Override
    public synchronized void close() throws IOException {
        if (!closed) {
            closed = true;
            try {
                samplesWriter.flush();
                samplesWriter.close();
            } finally {
                summaryWriter.flush();
                summaryWriter.close();
            }
        }
    }
}
