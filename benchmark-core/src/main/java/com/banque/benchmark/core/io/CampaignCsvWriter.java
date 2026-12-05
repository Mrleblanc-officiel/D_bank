package com.banque.benchmark.core.io;

import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.CampaignStatus;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.stats.LatencyStats;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Écriture progressive et atomique par série des fichiers CSV ({@code samples-*.csv}, {@code summary-*.csv})
 * et du fichier de métadonnées ({@code metadata-*.properties}).
 */
public final class CampaignCsvWriter implements AutoCloseable {

    public static final String SAMPLES_HEADER =
            "campaign_id,scenario,rpc_method,server_host,server_port,account_id,warmup_calls,"
                    + "client_os,java_version,run,request_index,latency_ns";

    public static final String SUMMARY_HEADER =
            "campaign_id,scenario,rpc_method,measurement_mode,server_host,server_port,server_state,account_id,"
                    + "warmup_calls,client_os,java_version,run,run_started_at,run_finished_at,calls,total_ms,"
                    + "mean_ms,median_ms,p95_ms,min_ms,max_ms,stddev_ms,cv_percent,serial_calls_per_second,"
                    + "client_gc_count_delta,client_gc_time_ms_delta,client_jit_time_ms_delta";

    private final BenchmarkConfig config;
    private final String campaignId;
    private final OffsetDateTime startedAt;
    private final String clientOs;
    private final String clientArch;
    private final int clientCpuCores;
    private final String clientJavaVersion;
    private final String clientJavaVendor;
    private final String clientJvm;
    private final String gitCommit;

    private final Path samplesFile;
    private final Path summaryFile;
    private final Path metadataFile;

    private final BufferedWriter samplesWriter;
    private final BufferedWriter summaryWriter;
    private final List<SeriesResult> recordedSeries = new ArrayList<>();

    private volatile CampaignStatus status = CampaignStatus.EN_COURS;
    private volatile long totalMeasuredCalls = 0L;
    private volatile String errorDetail = "";
    private volatile OffsetDateTime finishedAt;
    private volatile LatencyStats.InterRunSummary interRunSummary;
    private boolean closed = false;

    public CampaignCsvWriter(BenchmarkConfig config, OffsetDateTime startedAt) throws IOException {
        this.config = config;
        this.startedAt = startedAt;
        Files.createDirectories(config.outputDirectory());

        String ts = startedAt.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        this.campaignId = config.scenario() + "-" + ts;

        this.clientOs = CampaignMetadata.detectCurrentClientOs();
        this.clientArch = System.getProperty("os.arch", "inconnue");
        this.clientCpuCores = Runtime.getRuntime().availableProcessors();
        this.clientJavaVersion = CampaignMetadata.detectCurrentJavaVersion();
        this.clientJavaVendor = System.getProperty("java.vendor", "inconnu");
        this.clientJvm = CampaignMetadata.detectCurrentJvm();
        this.gitCommit = CampaignMetadata.detectGitCommit();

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

    public synchronized void recordCompletedRun(SeriesResult series, long[] latenciesNs) throws IOException {
        if (closed) {
            throw new IllegalStateException("CampaignCsvWriter déjà fermé.");
        }

        String rpcName = config.operation().grpcMethodName();
        for (int i = 0; i < latenciesNs.length; i++) {
            samplesWriter.write(csv(campaignId));
            samplesWriter.write(',');
            samplesWriter.write(csv(config.scenario()));
            samplesWriter.write(',');
            samplesWriter.write(csv(rpcName));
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
            samplesWriter.write(Integer.toString(series.runIndex()));
            samplesWriter.write(',');
            samplesWriter.write(Integer.toString(i + 1));
            samplesWriter.write(',');
            samplesWriter.write(Long.toString(latenciesNs[i]));
            samplesWriter.newLine();
        }
        samplesWriter.flush();

        summaryWriter.write(String.join(",",
                csv(campaignId),
                csv(config.scenario()),
                csv(rpcName),
                csv(BenchmarkConfig.MEASUREMENT_MODE),
                csv(config.host()),
                Integer.toString(config.port()),
                csv(config.serverState()),
                csv(config.accountId()),
                Integer.toString(config.warmupCalls()),
                csv(clientOs),
                csv(clientJavaVersion),
                Integer.toString(series.runIndex()),
                csv(series.startedAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)),
                csv(series.finishedAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)),
                Integer.toString(series.calls()),
                decimal(series.totalMs()),
                decimal(series.meanMs()),
                decimal(series.medianMs()),
                decimal(series.p95Ms()),
                decimal(series.minMs()),
                decimal(series.maxMs()),
                decimal(series.stdDevMs()),
                decimal(series.cvPercent()),
                decimal(series.serialCallsPerSecond()),
                Long.toString(series.clientGcCountDelta()),
                Long.toString(series.clientGcTimeMsDelta()),
                Long.toString(series.clientJitTimeMsDelta())
        ));
        summaryWriter.newLine();
        summaryWriter.flush();

        recordedSeries.add(series);
        totalMeasuredCalls += series.calls();
        interRunSummary = computeInterRunSummaryIfAny();
        writeMetadataSnapshot();
    }

    public synchronized void markCompleted() throws IOException {
        this.status = CampaignStatus.TERMINEE;
        this.finishedAt = OffsetDateTime.now();
        this.interRunSummary = computeInterRunSummaryIfAny();
        writeMetadataSnapshot();
    }

    public synchronized void markCancelled(String reason) throws IOException {
        this.status = CampaignStatus.ANNULEE;
        this.errorDetail = reason == null ? "Campagne annulée par l'opérateur." : reason;
        this.finishedAt = OffsetDateTime.now();
        this.interRunSummary = computeInterRunSummaryIfAny();
        flushQuietly();
        writeMetadataSnapshot();
    }

    public synchronized void markFailed(String reason) throws IOException {
        this.status = CampaignStatus.ERREUR;
        this.errorDetail = reason == null ? "Erreur inconnue" : reason;
        this.finishedAt = OffsetDateTime.now();
        this.interRunSummary = computeInterRunSummaryIfAny();
        flushQuietly();
        writeMetadataSnapshot();
    }

    public synchronized void markInterruptedIfRunning(String reason) {
        if (this.status == CampaignStatus.EN_COURS) {
            this.status = CampaignStatus.INTERROMPUE;
            this.errorDetail = reason == null ? "Interruption externe" : reason;
            this.finishedAt = OffsetDateTime.now();
            this.interRunSummary = computeInterRunSummaryIfAny();
            flushQuietly();
            try {
                writeMetadataSnapshot();
            } catch (IOException ignored) {
            }
        }
    }

    public synchronized CampaignReport buildReport() {
        return new CampaignReport(
                buildMetadata(),
                recordedSeries,
                Optional.ofNullable(interRunSummary),
                summaryFile,
                samplesFile,
                metadataFile
        );
    }

    public synchronized CampaignMetadata buildMetadata() {
        return new CampaignMetadata(
                campaignId,
                status,
                startedAt,
                finishedAt,
                config.scenario(),
                config.operation().grpcMethodName(),
                BenchmarkConfig.MEASUREMENT_MODE,
                config.host(),
                config.port(),
                config.serverState(),
                "non_disponible",
                config.username(),
                config.accountId(),
                clientOs,
                clientArch,
                clientCpuCores,
                clientJavaVersion,
                clientJavaVendor,
                clientJvm,
                gitCommit,
                config.warmupCalls(),
                config.callsPerRun(),
                config.runs(),
                config.deadlineSeconds(),
                recordedSeries.size(),
                totalMeasuredCalls,
                errorDetail
        );
    }

    private LatencyStats.InterRunSummary computeInterRunSummaryIfAny() {
        if (recordedSeries.isEmpty()) return null;
        double[] means = new double[recordedSeries.size()];
        for (int i = 0; i < recordedSeries.size(); i++) {
            means[i] = recordedSeries.get(i).meanMs();
        }
        return LatencyStats.summarizeRunMeansMs(means);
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
        CampaignMetadata m = buildMetadata();
        StringBuilder sb = new StringBuilder(1200);
        sb.append("# DAOBANK — Métadonnées de campagne de benchmark gRPC (benchmark-core)\n");
        sb.append("# Aucun mot de passe ni jeton d'authentification n'est enregistré dans ce fichier.\n");
        prop(sb, "campaign.id", m.campaignId());
        prop(sb, "campaign.status", m.status().name());
        prop(sb, "campaign.started_at", m.startedAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        prop(sb, "campaign.finished_at",
                m.finishedAt() == null ? "" : m.finishedAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        prop(sb, "campaign.scenario", m.scenario());
        prop(sb, "campaign.rpc", m.rpcMethod());
        prop(sb, "campaign.mode", m.measurementMode());

        prop(sb, "server.host", m.serverHost());
        prop(sb, "server.port", Integer.toString(m.serverPort()));
        prop(sb, "server.state_declared", m.serverStateDeclared());
        prop(sb, "server.java_version", m.serverJavaVersion());

        prop(sb, "client.username", m.username());
        prop(sb, "client.account_id", m.accountId());
        prop(sb, "client.os", m.clientOs());
        prop(sb, "client.arch", m.clientArch());
        prop(sb, "client.cpu_cores", Integer.toString(m.clientCpuCores()));
        prop(sb, "client.java_version", m.clientJavaVersion());
        prop(sb, "client.java_vendor", m.clientJavaVendor());
        prop(sb, "client.jvm", m.clientJvm());
        prop(sb, "client.git_commit", m.gitCommit());

        prop(sb, "parameters.warmup_calls_per_run", Integer.toString(m.warmupCallsPerRun()));
        prop(sb, "parameters.measured_calls_per_run", Integer.toString(m.measuredCallsPerRun()));
        prop(sb, "parameters.planned_runs", Integer.toString(m.plannedRuns()));
        prop(sb, "parameters.deadline_seconds", Integer.toString(m.deadlineSeconds()));

        prop(sb, "progress.completed_runs", Integer.toString(m.completedRuns()));
        prop(sb, "progress.total_measured_calls", Long.toString(m.totalMeasuredCalls()));
        prop(sb, "error.detail", m.errorDetail());

        if (interRunSummary != null) {
            prop(sb, "results.mean_of_run_means_ms", decimal(interRunSummary.meanOfMeansMs()));
            prop(sb, "results.median_of_run_means_ms", decimal(interRunSummary.medianOfMeansMs()));
            prop(sb, "results.min_run_mean_ms", decimal(interRunSummary.minRunMeanMs()));
            prop(sb, "results.max_run_mean_ms", decimal(interRunSummary.maxRunMeanMs()));
            prop(sb, "results.inter_run_stddev_ms", decimal(interRunSummary.stdDevAcrossRunsMs()));
            prop(sb, "results.inter_run_cv_percent", decimal(interRunSummary.cvAcrossRunsPercent()));
            prop(sb, "results.first_to_last_drift_percent", decimal(interRunSummary.firstToLastDriftPercent()));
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

    public static String decimal(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    public static String csv(String value) {
        String v = value == null ? "" : value;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    public String campaignId() { return campaignId; }
    public Path samplesFile() { return samplesFile; }
    public Path summaryFile() { return summaryFile; }
    public Path metadataFile() { return metadataFile; }
    public int completedRuns() { return recordedSeries.size(); }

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
