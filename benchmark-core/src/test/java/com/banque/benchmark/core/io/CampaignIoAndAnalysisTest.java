package com.banque.benchmark.core.io;

import com.banque.benchmark.core.analysis.CampaignAnalyzer;
import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.config.RpcOperation;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.CampaignStatus;
import com.banque.benchmark.core.model.SeriesResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignIoAndAnalysisTest {

    @TempDir
    Path tempDir;

    @Test
    void ecritRelitEtCompareDeuxCampagnesAvecGardeFousMethodologiques() throws IOException {
        BenchmarkConfig cfgFroid = BenchmarkConfig.builder()
                .host("localhost")
                .port(50051)
                .username("demo")
                .password("MotDePasseConfidentiel!".toCharArray())
                .scenario("local-ubuntu-froid")
                .operation(RpcOperation.GET_BALANCE)
                .warmupCalls(3000)
                .callsPerRun(4)
                .runs(2)
                .accountId("ACC0001")
                .outputDirectory(tempDir)
                .serverState("froid")
                .build();

        OffsetDateTime t0 = OffsetDateTime.parse("2026-12-05T01:00:00Z");
        Path summaryFroid;
        try (CampaignCsvWriter writer = new CampaignCsvWriter(cfgFroid, t0)) {
            summaryFroid = writer.summaryFile();
            writer.recordCompletedRun(
                    new SeriesResult(1, t0, t0.plusSeconds(1), 4, 8.0, 2.0, 2.0, 2.5, 1.5, 2.5, 0.4, 20.0, 500.0, 0, 0, 120),
                    new long[]{1_500_000L, 2_000_000L, 2_000_000L, 2_500_000L});
            writer.recordCompletedRun(
                    new SeriesResult(2, t0.plusSeconds(1), t0.plusSeconds(2), 4, 4.0, 1.0, 1.0, 1.2, 0.8, 1.2, 0.16, 16.0, 1000.0, 0, 0, 10),
                    new long[]{800_000L, 1_000_000L, 1_000_000L, 1_200_000L});
            writer.markCompleted();
        }

        BenchmarkConfig cfgWifi = BenchmarkConfig.builder()
                .host("192.168.1.20")
                .port(50051)
                .username("demo")
                .password("MotDePasseConfidentiel!".toCharArray())
                .scenario("wifi-ubuntu-windows")
                .operation(RpcOperation.GET_BALANCE)
                .warmupCalls(1000) // échauffement différent -> doit déclencher un avertissement méthodologique
                .callsPerRun(4)
                .runs(2)
                .accountId("ACC0001")
                .outputDirectory(tempDir)
                .serverState("chaud")
                .build();

        Path summaryWifi;
        OffsetDateTime t1 = t0.plusMinutes(5);
        try (CampaignCsvWriter writer = new CampaignCsvWriter(cfgWifi, t1)) {
            summaryWifi = writer.summaryFile();
            writer.recordCompletedRun(
                    new SeriesResult(1, t1, t1.plusSeconds(1), 4, 20.0, 5.0, 5.0, 6.0, 4.0, 6.0, 0.8, 16.0, 200.0, 0, 0, 30),
                    new long[]{4_000_000L, 5_000_000L, 5_000_000L, 6_000_000L});
            writer.recordCompletedRun(
                    new SeriesResult(2, t1.plusSeconds(1), t1.plusSeconds(2), 4, 16.0, 4.0, 4.0, 5.0, 3.0, 5.0, 0.8, 20.0, 250.0, 0, 0, 5),
                    new long[]{3_000_000L, 4_000_000L, 4_000_000L, 5_000_000L});
            writer.markCompleted();
        }

        CampaignReport reloadedFroid = CampaignCsvReader.loadFromSummaryFile(summaryFroid);
        CampaignReport reloadedWifi = CampaignCsvReader.loadFromSummaryFile(summaryWifi);

        assertEquals(CampaignStatus.TERMINEE, reloadedFroid.metadata().status());
        assertEquals(2, reloadedFroid.series().size());
        assertEquals(1.5, reloadedFroid.interRunSummary().orElseThrow().meanOfMeansMs(), 1e-6);

        long[] samplesAll = CampaignCsvReader.loadSampleLatenciesNs(reloadedFroid.samplesFile(), 0);
        long[] samplesRun2 = CampaignCsvReader.loadSampleLatenciesNs(reloadedFroid.samplesFile(), 2);
        assertEquals(8, samplesAll.length);
        assertEquals(4, samplesRun2.length);

        CampaignAnalyzer.ComparisonResult cmp = CampaignAnalyzer.compare(reloadedFroid, reloadedWifi);
        assertFalse(cmp.strictlyComparableConditions(), "Échauffement différent : ne doit pas être jugé strictement comparable");
        assertEquals(3.0, cmp.deltaMeanMs(), 1e-6); // 4.5 ms - 1.5 ms = +3.0 ms
        assertEquals(3.0, cmp.ratioCandidateOverBaseline(), 1e-6);
        assertTrue(cmp.methodologicalWarnings().stream().anyMatch(w -> w.contains("Échauffement différent")));
        assertTrue(cmp.methodologicalWarnings().stream().anyMatch(w -> w.contains("État déclaré du serveur")));

        List<CampaignReport> discovered = CampaignCsvReader.scanDirectory(tempDir);
        assertEquals(2, discovered.size());

        // Vérifie l'absence totale du mot de passe dans tout le répertoire
        for (Path p : Files.list(tempDir).toList()) {
            assertFalse(Files.readString(p).contains("MotDePasseConfidentiel!"));
        }
    }

    @Test
    void relitAncienFormatCsvArchiveAvantPhase1() throws IOException {
        Path legacySummary = tempDir.resolve("summary-local-ubuntu-20261204-233503.csv");
        String legacyContent = """
                scenario,server_host,client_os,java_version,run,calls,total_ms,mean_ms,median_ms,p95_ms,min_ms,max_ms,serial_calls_per_second
                "local-ubuntu","localhost","Linux 7.0.0-44-generic","21.0.13.1",1,1000,232914.520438,232.912567,231.160822,251.354200,209.330247,349.443128,4.293421
                "local-ubuntu","localhost","Linux 7.0.0-44-generic","21.0.13.1",2,1000,227955.776711,227.952877,226.201846,244.448478,207.390697,323.742798,4.386816
                """;
        Files.writeString(legacySummary, legacyContent, StandardCharsets.UTF_8);

        CampaignReport report = CampaignCsvReader.loadFromSummaryFile(legacySummary);
        assertEquals(CampaignStatus.ARCHIVE_IMPORTEE, report.metadata().status());
        assertEquals("local-ubuntu", report.metadata().scenario());
        assertEquals("localhost", report.metadata().serverHost());
        assertEquals(-1, report.metadata().warmupCallsPerRun(), "Warmup non enregistré dans l'archive historique");
        assertEquals(2, report.series().size());
        assertEquals(2000L, report.metadata().totalMeasuredCalls());
    }
}
