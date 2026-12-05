package com.banque.benchmark;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignWriterTest {

    @TempDir
    Path tempDir;

    private BenchmarkConfig sampleConfig(String password) {
        return new BenchmarkConfig(
                "localhost", 50051, "demo", password.toCharArray(),
                "test-local", 3000, 4, 2, "ACC0001", 5,
                tempDir, "froid", false
        );
    }

    @Test
    void ecritProgressivementSeriesEtConserveDonneesSiInterrompueSansFuiteDeMotDePasse() throws IOException {
        String secret = "MotDePasseSuperSecret42!";
        BenchmarkConfig cfg = sampleConfig(secret);
        OffsetDateTime t0 = OffsetDateTime.now();

        Path samplesPath;
        Path summaryPath;
        Path metaPath;

        try (CampaignWriter writer = new CampaignWriter(cfg, t0)) {
            samplesPath = writer.samplesFile();
            summaryPath = writer.summaryFile();
            metaPath = writer.metadataFile();

            // Dès l'ouverture, les 3 fichiers existent et le statut est EN_COURS
            assertTrue(Files.exists(samplesPath));
            assertTrue(Files.exists(summaryPath));
            assertTrue(Files.exists(metaPath));
            assertTrue(Files.readString(metaPath).contains("campaign.status=EN_COURS"));

            // Série 1 achevée -> écrite immédiatement sur disque avant la série 2
            long[] run1 = {1_000_000L, 1_200_000L, 1_100_000L, 1_500_000L};
            BenchmarkStats stats1 = BenchmarkStats.fromNanoseconds(run1);
            CampaignWriter.JvmSnapshot snap = new CampaignWriter.JvmSnapshot(1, 5, 20);
            CampaignWriter.JvmSnapshot snapAfter = new CampaignWriter.JvmSnapshot(2, 8, 35);

            writer.recordCompletedRun(1, t0, t0.plusSeconds(1), run1, 4_800_000L, stats1, snap, snapAfter);

            List<String> samplesAfterRun1 = Files.readAllLines(samplesPath);
            List<String> summaryAfterRun1 = Files.readAllLines(summaryPath);
            assertEquals(1 + 4, samplesAfterRun1.size(), "En-tête + 4 échantillons dès la fin de la série 1");
            assertEquals(1 + 1, summaryAfterRun1.size(), "En-tête + 1 ligne de synthèse dès la fin de la série 1");

            // Simulation d'une interruption Ctrl+C pendant la série 2
            writer.markInterruptedIfRunning("Signal SIGINT reçu pendant la série 2");
        }

        String metaContent = Files.readString(metaPath);
        String summaryContent = Files.readString(summaryPath);
        String samplesContent = Files.readString(samplesPath);

        assertTrue(metaContent.contains("campaign.status=INTERROMPUE"));
        assertTrue(metaContent.contains("progress.completed_runs=1"));
        assertTrue(metaContent.contains("progress.total_measured_calls=4"));
        assertTrue(metaContent.contains("parameters.warmup_calls_per_run=3000"));
        assertTrue(metaContent.contains("server.state_declared=froid"));

        // Garantit qu'aucun fichier généré ne contient le mot de passe
        assertFalse(metaContent.contains(secret));
        assertFalse(summaryContent.contains(secret));
        assertFalse(samplesContent.contains(secret));
    }

    @Test
    void enregistreStatutTermineeEtSyntheseInterSeries() throws IOException {
        BenchmarkConfig cfg = sampleConfig("pw");
        OffsetDateTime t0 = OffsetDateTime.now();

        Path metaPath;
        try (CampaignWriter writer = new CampaignWriter(cfg, t0)) {
            metaPath = writer.metadataFile();
            CampaignWriter.JvmSnapshot s0 = new CampaignWriter.JvmSnapshot(0, 0, 10);
            long[] r1 = {1_000_000L, 1_000_000L, 1_000_000L, 1_000_000L};
            long[] r2 = {2_000_000L, 2_000_000L, 2_000_000L, 2_000_000L};

            BenchmarkStats st1 = BenchmarkStats.fromNanoseconds(r1);
            BenchmarkStats st2 = BenchmarkStats.fromNanoseconds(r2);
            writer.recordCompletedRun(1, t0, t0.plusSeconds(1), r1, 4_000_000L, st1, s0, s0);
            writer.recordCompletedRun(2, t0.plusSeconds(1), t0.plusSeconds(2), r2, 8_000_000L, st2, s0, s0);
            writer.markCompleted(BenchmarkStats.acrossRunMeans(new double[]{st1.meanNs(), st2.meanNs()}));
        }

        String meta = Files.readString(metaPath);
        assertTrue(meta.contains("campaign.status=TERMINEE"));
        assertTrue(meta.contains("progress.completed_runs=2"));
        assertTrue(meta.contains("results.mean_of_run_means_ms=1.500000"));
    }
}
