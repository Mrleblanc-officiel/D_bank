package com.banque.benchmark.core.runner;

import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.SeriesResult;

/**
 * Interface de rappel (callback) indépendante de JavaFX permettant de suivre en temps réel la progression
 * d'une campagne (pour affichage console ou mise à jour asynchrone dans Benchmark Studio).
 */
public interface BenchmarkProgressListener {

    BenchmarkProgressListener NO_OP = new BenchmarkProgressListener() {};

    /** Phase courante d'exécution d'une série. */
    enum Phase {
        CONNEXION,
        ECHAUFFEMENT,
        MESURE,
        TERMINEE,
        ANNULEE,
        ERREUR
    }

    /** Instantané d'avancement transmis périodiquement pendant l'échauffement et les mesures. */
    record ProgressSnapshot(
            Phase phase,
            int currentRun,
            int totalRuns,
            int currentCallInPhase,
            int totalCallsInPhase,
            long completedOverallCalls,
            long totalPlannedOverallCalls,
            long elapsedMillis
    ) {
        public double overallFraction() {
            if (totalPlannedOverallCalls <= 0) return 0.0;
            return Math.min(1.0, (double) completedOverallCalls / totalPlannedOverallCalls);
        }
    }

    default void onCampaignStarted(CampaignMetadata initialMetadata, String authenticatedUser) {}

    default void onProgress(ProgressSnapshot progress) {}

    default void onSeriesCompleted(SeriesResult seriesResult) {}

    default void onCampaignFinished(CampaignReport finalReport) {}

    default void onCampaignError(String errorMessage, Throwable exception) {}
}
