package com.banque.benchmark.core.analysis;

import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.CampaignStatus;
import com.banque.benchmark.core.stats.LatencyStats;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Analyse scientifique et comparaison contrôlée entre deux campagnes de benchmark.
 *
 * <p>Empêche les erreurs méthodologiques courantes :
 * détecte et signale systématiquement les différences de conditions expérimentales (RPC différent,
 * nombre d'appels d'échauffement différent ou inconnu, état serveur froid vs chaud, campagne incomplète,
 * version Java ou système d'exploitation différents) afin de ne jamais attribuer abusivement un écart
 * au seul réseau Wi-Fi.
 */
public final class CampaignAnalyzer {

    private CampaignAnalyzer() {}

    /** Résultat structuré de la comparaison entre une campagne de référence (baseline) et une campagne candidate. */
    public record ComparisonResult(
            String baselineCampaignId,
            String candidateCampaignId,
            double baselineMeanMs,
            double candidateMeanMs,
            double deltaMeanMs,
            double ratioCandidateOverBaseline,
            double percentChangeMean,
            double baselineMedianOfMeansMs,
            double candidateMedianOfMeansMs,
            boolean strictlyComparableConditions,
            List<String> methodologicalWarnings
    ) {
        public String summaryFr() {
            String evolution = deltaMeanMs >= 0
                    ? String.format(Locale.ROOT, "+%.4f ms (+%.1f%%, x%.2f)",
                    deltaMeanMs, percentChangeMean, ratioCandidateOverBaseline)
                    : String.format(Locale.ROOT, "%.4f ms (%.1f%%, x%.2f)",
                    deltaMeanMs, percentChangeMean, ratioCandidateOverBaseline);
            return "Référence [" + baselineCampaignId + " : " + String.format(Locale.ROOT, "%.4f ms", baselineMeanMs)
                    + "] -> Candidat [" + candidateCampaignId + " : "
                    + String.format(Locale.ROOT, "%.4f ms", candidateMeanMs) + "] : " + evolution;
        }
    }

    public static ComparisonResult compare(CampaignReport baseline, CampaignReport candidate) {
        if (baseline == null || candidate == null) {
            throw new IllegalArgumentException("Les deux campagnes à comparer sont obligatoires.");
        }
        LatencyStats.InterRunSummary baseSum = baseline.interRunSummary()
                .orElseThrow(() -> new IllegalArgumentException(
                        "La campagne de référence ne contient aucune série mesurée : "
                                + baseline.metadata().campaignId()));
        LatencyStats.InterRunSummary candSum = candidate.interRunSummary()
                .orElseThrow(() -> new IllegalArgumentException(
                        "La campagne candidate ne contient aucune série mesurée : "
                                + candidate.metadata().campaignId()));

        List<String> warnings = new ArrayList<>();
        boolean strictlyComparable = true;

        CampaignMetadata bm = baseline.metadata();
        CampaignMetadata cm = candidate.metadata();

        if (!bm.rpcMethod().equals(cm.rpcMethod())) {
            strictlyComparable = false;
            warnings.add("Opérations RPC différentes : '" + bm.rpcMethod() + "' vs '" + cm.rpcMethod() + "'.");
        }
        if (!bm.measurementMode().equals(cm.measurementMode())) {
            strictlyComparable = false;
            warnings.add("Modes de mesure différents : '" + bm.measurementMode() + "' vs '" + cm.measurementMode() + "'.");
        }
        if (bm.status() == CampaignStatus.INTERROMPUE || bm.status() == CampaignStatus.ERREUR
                || cm.status() == CampaignStatus.INTERROMPUE || cm.status() == CampaignStatus.ERREUR) {
            strictlyComparable = false;
            warnings.add("Au moins une campagne est incomplète (" + bm.status() + " / " + cm.status() + ").");
        }
        if (bm.warmupCallsPerRun() < 0 || cm.warmupCallsPerRun() < 0) {
            strictlyComparable = false;
            warnings.add("Nombre d'appels d'échauffement inconnu sur au moins une archive importée.");
        } else if (bm.warmupCallsPerRun() != cm.warmupCallsPerRun()) {
            strictlyComparable = false;
            warnings.add("Échauffement différent : " + bm.warmupCallsPerRun()
                    + " vs " + cm.warmupCallsPerRun() + " appels avant chaque série.");
        }
        if (bm.measuredCallsPerRun() != cm.measuredCallsPerRun() || bm.completedRuns() != cm.completedRuns()) {
            strictlyComparable = false;
            warnings.add("Volume d'échantillonnage différent : "
                    + bm.completedRuns() + "x" + bm.measuredCallsPerRun() + " vs "
                    + cm.completedRuns() + "x" + cm.measuredCallsPerRun() + " appels.");
        }
        if (!bm.serverStateDeclared().equalsIgnoreCase(cm.serverStateDeclared())) {
            warnings.add("État déclaré du serveur différent : '" + bm.serverStateDeclared()
                    + "' vs '" + cm.serverStateDeclared() + "' (impact possible du compilateur JIT serveur).");
        }
        if (!bm.clientOs().equals(cm.clientOs()) || !bm.serverHost().equals(cm.serverHost())) {
            warnings.add("Environnement machine/réseau distinct (" + bm.clientOs() + " -> " + bm.serverHost()
                    + " vs " + cm.clientOs() + " -> " + cm.serverHost()
                    + ") : l'écart combine réseau, OS et matériel.");
        }
        if (!bm.clientJavaVersion().equals(cm.clientJavaVersion())) {
            warnings.add("Versions Java clientes différentes : "
                    + bm.clientJavaVersion() + " vs " + cm.clientJavaVersion() + ".");
        }

        double bMean = baseSum.meanOfMeansMs();
        double cMean = candSum.meanOfMeansMs();
        double delta = cMean - bMean;
        double ratio = bMean > 0.0 ? (cMean / bMean) : 0.0;
        double pct = bMean > 0.0 ? ((delta / bMean) * 100.0) : 0.0;

        return new ComparisonResult(
                bm.campaignId(),
                cm.campaignId(),
                bMean,
                cMean,
                delta,
                ratio,
                pct,
                baseSum.medianOfMeansMs(),
                candSum.medianOfMeansMs(),
                strictlyComparable,
                List.copyOf(warnings)
        );
    }
}
