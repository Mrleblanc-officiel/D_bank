package com.banque.benchmark.core.io;

import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.CampaignStatus;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.stats.LatencyStats;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Lecture, découverte et reconstruction de campagnes de benchmark depuis les fichiers CSV et {@code .properties}.
 *
 * <p>Compatibilité ascendante intégrale :
 * accepte aussi bien les nouveaux CSV enrichis (Phase 1 / Phase 2 avec {@code metadata-*.properties}) que les
 * anciens fichiers archivés à 13 colonnes ({@code summary-local-ubuntu-20261204-*.csv}) produits avant la Phase 1,
 * en signalant explicitement les métadonnées absentes ({@code warmupCallsPerRun = -1}, statut {@code ARCHIVE_IMPORTEE}).
 */
public final class CampaignCsvReader {

    private CampaignCsvReader() {}

    /**
     * Parcourt un dossier et charge toutes les campagnes détectées (triées de la plus récente à la plus ancienne).
     */
    public static List<CampaignReport> scanDirectory(Path directory) throws IOException {
        if (directory == null || !Files.isDirectory(directory)) {
            return List.of();
        }
        List<Path> summaryFiles;
        try (Stream<Path> stream = Files.list(directory)) {
            summaryFiles = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.startsWith("summary-") && name.endsWith(".csv") && !name.startsWith(".~lock.");
                    })
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                    .toList();
        }

        List<CampaignReport> reports = new ArrayList<>(summaryFiles.size());
        for (Path summaryFile : summaryFiles) {
            reports.add(loadFromSummaryFile(summaryFile));
        }
        return reports;
    }

    /**
     * Charge une campagne à partir de son fichier {@code summary-<id>.csv} (et associe automatiquement
     * {@code metadata-<id>.properties} et {@code samples-<id>.csv} s'ils sont présents dans le même dossier).
     */
    public static CampaignReport loadFromSummaryFile(Path summaryFile) throws IOException {
        if (summaryFile == null || !Files.isRegularFile(summaryFile)) {
            throw new IllegalArgumentException("Fichier de synthèse introuvable : " + summaryFile);
        }

        String fileName = summaryFile.getFileName().toString();
        String derivedId = fileName.startsWith("summary-") && fileName.endsWith(".csv")
                ? fileName.substring("summary-".length(), fileName.length() - ".csv".length())
                : fileName.replace(".csv", "");

        Path parent = summaryFile.getParent() == null ? Path.of(".") : summaryFile.getParent();
        Path candidateSamples = parent.resolve("samples-" + derivedId + ".csv");
        Path candidateMetadata = parent.resolve("metadata-" + derivedId + ".properties");

        List<String> lines = Files.readAllLines(summaryFile, StandardCharsets.UTF_8);
        if (lines.isEmpty()) {
            throw new IOException("Fichier CSV vide : " + summaryFile);
        }

        List<String> headerCols = parseCsvLine(lines.get(0));
        Map<String, Integer> colIndex = new HashMap<>();
        for (int i = 0; i < headerCols.size(); i++) {
            colIndex.put(headerCols.get(i).trim(), i);
        }

        List<SeriesResult> series = new ArrayList<>();
        List<String> firstRowValues = null;

        for (int rowIdx = 1; rowIdx < lines.size(); rowIdx++) {
            String raw = lines.get(rowIdx).trim();
            if (raw.isEmpty()) continue;
            List<String> cols = parseCsvLine(raw);
            if (firstRowValues == null) {
                firstRowValues = cols;
            }
            series.add(parseSeriesRow(colIndex, cols));
        }

        Optional<LatencyStats.InterRunSummary> interRun = Optional.empty();
        if (!series.isEmpty()) {
            double[] means = series.stream().mapToDouble(SeriesResult::meanMs).toArray();
            interRun = Optional.of(LatencyStats.summarizeRunMeansMs(means));
        }

        CampaignMetadata metadata = Files.isRegularFile(candidateMetadata)
                ? loadMetadataProperties(candidateMetadata, series.size())
                : inferMetadataFromCsv(derivedId, colIndex, firstRowValues, series);

        return new CampaignReport(
                metadata,
                series,
                interRun,
                summaryFile,
                Files.isRegularFile(candidateSamples) ? candidateSamples : null,
                Files.isRegularFile(candidateMetadata) ? candidateMetadata : null
        );
    }

    /**
     * Lit toutes les latences brutes (en nanosecondes) d'un fichier {@code samples-*.csv},
     * ou seulement celles d'une série donnée si {@code filterRunIndex > 0}.
     */
    public static long[] loadSampleLatenciesNs(Path samplesFile, int filterRunIndex) throws IOException {
        if (samplesFile == null || !Files.isRegularFile(samplesFile)) {
            throw new IllegalArgumentException("Fichier d'échantillons introuvable : " + samplesFile);
        }
        try (BufferedReader reader = Files.newBufferedReader(samplesFile, StandardCharsets.UTF_8)) {
            String header = reader.readLine();
            if (header == null) return new long[0];
            List<String> headerCols = parseCsvLine(header);
            int runCol = headerCols.indexOf("run");
            int latencyCol = headerCols.indexOf("latency_ns");
            if (latencyCol < 0) {
                throw new IOException("Colonne 'latency_ns' absente de " + samplesFile);
            }

            List<Long> values = new ArrayList<>(5_000);
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                List<String> cols = parseCsvLine(line);
                if (filterRunIndex > 0 && runCol >= 0) {
                    int r = Integer.parseInt(cols.get(runCol).trim());
                    if (r != filterRunIndex) continue;
                }
                values.add(Long.parseLong(cols.get(latencyCol).trim()));
            }
            long[] array = new long[values.size()];
            for (int i = 0; i < values.size(); i++) {
                array[i] = values.get(i);
            }
            return array;
        }
    }

    private static SeriesResult parseSeriesRow(Map<String, Integer> idx, List<String> cols) {
        int run = getInt(idx, cols, "run", 1);
        OffsetDateTime started = getOffsetDateTime(idx, cols, "run_started_at");
        OffsetDateTime finished = getOffsetDateTime(idx, cols, "run_finished_at");
        int calls = getInt(idx, cols, "calls", 0);
        double totalMs = getDouble(idx, cols, "total_ms", 0.0);
        double meanMs = getDouble(idx, cols, "mean_ms", 0.0);
        double medianMs = getDouble(idx, cols, "median_ms", 0.0);
        double p95Ms = getDouble(idx, cols, "p95_ms", 0.0);
        double minMs = getDouble(idx, cols, "min_ms", 0.0);
        double maxMs = getDouble(idx, cols, "max_ms", 0.0);
        double stdDevMs = getDouble(idx, cols, "stddev_ms", -1.0);
        double cvPercent = getDouble(idx, cols, "cv_percent", -1.0);
        double callsPerSec = getDouble(idx, cols, "serial_calls_per_second", 0.0);
        long gcCount = getLong(idx, cols, "client_gc_count_delta", -1L);
        long gcTime = getLong(idx, cols, "client_gc_time_ms_delta", -1L);
        long jitTime = getLong(idx, cols, "client_jit_time_ms_delta", -1L);

        return new SeriesResult(
                run, started, finished, calls, totalMs,
                meanMs, medianMs, p95Ms, minMs, maxMs,
                stdDevMs, cvPercent, callsPerSec,
                gcCount, gcTime, jitTime
        );
    }

    private static CampaignMetadata loadMetadataProperties(Path metadataFile, int fallbackCompletedRuns)
            throws IOException {
        Properties props = new Properties();
        try (Reader r = Files.newBufferedReader(metadataFile, StandardCharsets.UTF_8)) {
            props.load(r);
        }
        CampaignStatus status;
        try {
            status = CampaignStatus.valueOf(props.getProperty("campaign.status", "ARCHIVE_IMPORTEE"));
        } catch (IllegalArgumentException e) {
            status = CampaignStatus.ARCHIVE_IMPORTEE;
        }
        OffsetDateTime started = parseIsoOrNull(props.getProperty("campaign.started_at"));
        OffsetDateTime finished = parseIsoOrNull(props.getProperty("campaign.finished_at"));

        return new CampaignMetadata(
                props.getProperty("campaign.id", "inconnu"),
                status,
                started,
                finished,
                props.getProperty("campaign.scenario", "inconnu"),
                props.getProperty("campaign.rpc", "BankService/GetBalance"),
                props.getProperty("campaign.mode", BenchmarkConfig.MEASUREMENT_MODE),
                props.getProperty("server.host", "inconnu"),
                parseIntOrDefault(props.getProperty("server.port"), BenchmarkConfig.DEFAULT_PORT),
                props.getProperty("server.state_declared", "non-precise"),
                props.getProperty("server.java_version", "non_disponible"),
                props.getProperty("client.username", "inconnu"),
                props.getProperty("client.account_id", BenchmarkConfig.DEFAULT_ACCOUNT_ID),
                props.getProperty("client.os", "inconnu"),
                props.getProperty("client.arch", "inconnue"),
                parseIntOrDefault(props.getProperty("client.cpu_cores"), -1),
                props.getProperty("client.java_version", "inconnue"),
                props.getProperty("client.java_vendor", "inconnu"),
                props.getProperty("client.jvm", "inconnue"),
                props.getProperty("client.git_commit", "inconnu"),
                parseIntOrDefault(props.getProperty("parameters.warmup_calls_per_run"), -1),
                parseIntOrDefault(props.getProperty("parameters.measured_calls_per_run"), -1),
                parseIntOrDefault(props.getProperty("parameters.planned_runs"), fallbackCompletedRuns),
                parseIntOrDefault(props.getProperty("parameters.deadline_seconds"), -1),
                parseIntOrDefault(props.getProperty("progress.completed_runs"), fallbackCompletedRuns),
                parseLongOrDefault(props.getProperty("progress.total_measured_calls"), 0L),
                props.getProperty("error.detail", "")
        );
    }

    private static CampaignMetadata inferMetadataFromCsv(
            String derivedId,
            Map<String, Integer> idx,
            List<String> firstRow,
            List<SeriesResult> series
    ) {
        String scenario = firstRow == null ? derivedId : getString(idx, firstRow, "scenario", derivedId);
        String rpc = firstRow == null
                ? "BankService/GetBalance"
                : getString(idx, firstRow, "rpc_method", "BankService/GetBalance");
        String mode = firstRow == null
                ? BenchmarkConfig.MEASUREMENT_MODE
                : getString(idx, firstRow, "measurement_mode", BenchmarkConfig.MEASUREMENT_MODE);
        String host = firstRow == null ? "inconnu" : getString(idx, firstRow, "server_host", "inconnu");
        int port = firstRow == null ? BenchmarkConfig.DEFAULT_PORT : getInt(idx, firstRow, "server_port", 50051);
        String serverState = firstRow == null
                ? "non-enregistre"
                : getString(idx, firstRow, "server_state", "non-enregistre");
        String account = firstRow == null
                ? "ACC0001 (implicite)"
                : getString(idx, firstRow, "account_id", "ACC0001 (implicite)");
        int warmup = firstRow == null ? -1 : getInt(idx, firstRow, "warmup_calls", -1);
        String os = firstRow == null ? "inconnu" : getString(idx, firstRow, "client_os", "inconnu");
        String javaVer = firstRow == null ? "inconnue" : getString(idx, firstRow, "java_version", "inconnue");

        int callsPerRun = series.isEmpty() ? -1 : series.get(0).calls();
        long totalCalls = series.stream().mapToLong(SeriesResult::calls).sum();
        OffsetDateTime started = series.isEmpty() ? null : series.get(0).startedAt();
        OffsetDateTime finished = series.isEmpty() ? null : series.get(series.size() - 1).finishedAt();

        return new CampaignMetadata(
                derivedId,
                CampaignStatus.ARCHIVE_IMPORTEE,
                started,
                finished,
                scenario,
                rpc,
                mode,
                host,
                port,
                serverState,
                "non_disponible",
                "non_enregistre",
                account,
                os,
                "inconnue",
                -1,
                javaVer,
                "inconnu",
                "inconnue",
                "inconnu",
                warmup,
                callsPerRun,
                series.size(),
                -1,
                series.size(),
                totalCalls,
                ""
        );
    }

    /** Analyseur RFC 4180 minimal gérant les guillemets doubles échappés {@code ""}. */
    public static List<String> parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    result.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(c);
                }
            }
        }
        result.add(current.toString());
        return result;
    }

    private static String getString(Map<String, Integer> idx, List<String> cols, String name, String def) {
        Integer i = idx.get(name);
        if (i == null || i >= cols.size()) return def;
        String v = cols.get(i).trim();
        return v.isEmpty() ? def : v;
    }

    private static int getInt(Map<String, Integer> idx, List<String> cols, String name, int def) {
        String s = getString(idx, cols, name, "");
        return s.isEmpty() ? def : parseIntOrDefault(s, def);
    }

    private static long getLong(Map<String, Integer> idx, List<String> cols, String name, long def) {
        String s = getString(idx, cols, name, "");
        return s.isEmpty() ? def : parseLongOrDefault(s, def);
    }

    private static double getDouble(Map<String, Integer> idx, List<String> cols, String name, double def) {
        String s = getString(idx, cols, name, "");
        if (s.isEmpty()) return def;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static OffsetDateTime getOffsetDateTime(Map<String, Integer> idx, List<String> cols, String name) {
        return parseIsoOrNull(getString(idx, cols, name, ""));
    }

    private static OffsetDateTime parseIsoOrNull(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return OffsetDateTime.parse(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static int parseIntOrDefault(String raw, int def) {
        if (raw == null || raw.isBlank()) return def;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static long parseLongOrDefault(String raw, long def) {
        if (raw == null || raw.isBlank()) return def;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
