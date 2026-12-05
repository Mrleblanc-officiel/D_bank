package com.banque.benchmark.core.model;

import com.banque.benchmark.core.stats.LatencyStats;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Agrégat complet représentant une campagne de benchmark (issue d'une exécution directe ou chargée depuis disque).
 */
public record CampaignReport(
        CampaignMetadata metadata,
        List<SeriesResult> series,
        Optional<LatencyStats.InterRunSummary> interRunSummary,
        Path summaryFile,
        Path samplesFile,
        Path metadataFile
) {
    public CampaignReport {
        series = List.copyOf(series);
    }

    public boolean hasCompletedSeries() {
        return !series.isEmpty();
    }
}
