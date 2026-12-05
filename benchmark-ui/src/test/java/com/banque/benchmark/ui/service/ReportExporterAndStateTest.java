package com.banque.benchmark.ui.service;

import com.banque.benchmark.core.analysis.CampaignAnalyzer;
import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.CampaignStatus;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.stats.LatencyStats;
import com.banque.benchmark.ui.state.StudioState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ReportExporterAndStateTest {

    @TempDir
    Path tempDir;

    @Test
    void genereEtExporteRapportMarkdownCompletEnFrancais() throws IOException {
        OffsetDateTime t0 = OffsetDateTime.parse("2026-12-05T03:00:00Z");
        CampaignMetadata meta = new CampaignMetadata(
                "local-ubuntu-20261205-030000",
                CampaignStatus.TERMINEE,
                t0,
                t0.plusSeconds(10),
                "local-ubuntu",
                "BankService/GetBalance",
                "SEQUENTIAL_LATENCY_SINGLE_CLIENT",
                "localhost",
                50051,
                "chaud",
                "non_disponible",
                "demo",
                "ACC0001",
                "Linux 7.0",
                "amd64",
                4,
                "21.0.13.1",
                "Ubuntu",
                "OpenJDK 64-Bit Server VM",
                "716ee9b",
                3000,
                1000,
                2,
                5,
                2,
                2000L,
                ""
        );
        List<SeriesResult> series = List.of(
                new SeriesResult(1, t0, t0.plusSeconds(1), 1000, 900.0, 0.90, 0.82, 1.40, 0.40, 3.20, 0.25, 27.7, 1111.1, 0, 0, 180),
                new SeriesResult(2, t0.plusSeconds(1), t0.plusSeconds(2), 1000, 600.0, 0.60, 0.55, 0.95, 0.30, 2.10, 0.18, 30.0, 1666.7, 0, 0, 20)
        );
        CampaignReport report = new CampaignReport(
                meta,
                series,
                Optional.of(LatencyStats.summarizeRunMeansMs(new double[]{0.90, 0.60})),
                null, null, null
        );

        CampaignAnalyzer.ComparisonResult cmp = CampaignAnalyzer.compare(report, report);
        Path outMd = tempDir.resolve("rapport-test.md");
        ReportExporter.exportMarkdownToFile(report, cmp, outMd);

        String md = Files.readString(outMd);
        assertTrue(md.contains("# DAOBANK Benchmark Studio — Rapport de campagne"));
        assertTrue(md.contains("local-ubuntu-20261205-030000"));
        assertTrue(md.contains("0.7500 ms"));
        assertTrue(md.contains("Rappel méthodologique"));
    }

    @Test
    void studioStateUpsertEviteLesDoublonsSurMemeIdentifiant() {
        StudioState state = new StudioState();
        OffsetDateTime t0 = OffsetDateTime.now();
        CampaignMetadata m1 = new CampaignMetadata(
                "camp-1", CampaignStatus.TERMINEE, t0, t0, "s1", "BankService/GetBalance",
                "SEQUENTIAL_LATENCY_SINGLE_CLIENT", "localhost", 50051, "chaud", "n/d",
                "demo", "ACC0001", "Linux", "amd64", 4, "21", "Ubuntu", "OpenJDK", "abc",
                100, 100, 1, 5, 1, 100L, "");
        CampaignReport r1 = new CampaignReport(m1, List.of(), Optional.empty(), null, null, null);
        CampaignReport r1Updated = new CampaignReport(m1, List.of(), Optional.empty(), null, null, null);

        state.upsertCampaign(r1);
        state.upsertCampaign(r1Updated);
        assertEquals(1, state.campaigns().size());

        state.navigateTo(StudioState.Screen.ANALYSIS);
        assertEquals(StudioState.Screen.ANALYSIS, state.getActiveScreen());
    }
}
