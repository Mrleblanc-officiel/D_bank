package com.banque.benchmark.core.stats;

import java.util.Arrays;

/**
 * Indicateurs statistiques descriptifs calculés sur un échantillon de latences séquentielles.
 *
 * <p>Conventions mathématiques explicites :
 * <ul>
 *   <li><b>Unité interne</b> : nanosecondes ({@code long} / {@code double}), conversions en millisecondes exposées
 *       par méthodes dédiées sans perte de précision intermédiaire.</li>
 *   <li><b>Médiane (p50)</b> : valeur centrale pour un effectif impair, demi-somme des deux valeurs centrales
 *       pour un effectif pair.</li>
 *   <li><b>Percentiles p95 et p99</b> : méthode du rang le plus proche (<i>nearest-rank</i>),
 *       indice {@code ceil(p * n) - 1} sur le tableau trié, sans interpolation synthétique.</li>
 *   <li><b>Écart-type</b> : écart-type d'échantillon corrigé de Bessel ({@code n - 1}) pour {@code n >= 2},
 *       {@code 0.0} pour {@code n = 1}.</li>
 *   <li><b>Coefficient de variation (CV %)</b> : {@code (écart-type / moyenne) * 100}.</li>
 * </ul>
 */
public record LatencyStats(
        int count,
        long minNs,
        long maxNs,
        double meanNs,
        double medianNs,
        long p95Ns,
        long p99Ns,
        double stdDevNs,
        double cvPercent
) {

    public static final double NS_PER_MS = 1_000_000.0;

    public static LatencyStats fromNanoseconds(long[] values) {
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("L'échantillon de latences ne peut pas être vide.");
        }
        int n = values.length;
        long[] sorted = values.clone();
        Arrays.sort(sorted);

        if (sorted[0] < 0) {
            throw new IllegalArgumentException("Une latence ne peut pas être négative : " + sorted[0]);
        }

        double sum = 0.0;
        for (long v : sorted) {
            sum += v;
        }
        double mean = sum / n;

        double median = (n % 2 == 1)
                ? sorted[n / 2]
                : (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;

        long p95 = nearestRank(sorted, 0.95);
        long p99 = nearestRank(sorted, 0.99);

        double stdDev = 0.0;
        if (n >= 2) {
            double sqDiffSum = 0.0;
            for (long v : sorted) {
                double d = v - mean;
                sqDiffSum += d * d;
            }
            stdDev = Math.sqrt(sqDiffSum / (n - 1));
        }

        double cv = mean > 0.0 ? (stdDev / mean) * 100.0 : 0.0;
        return new LatencyStats(n, sorted[0], sorted[n - 1], mean, median, p95, p99, stdDev, cv);
    }

    /**
     * Calcule la dispersion inter-séries à partir des moyennes exactes (en millisecondes) de chaque série.
     * Utilisé à la fois sur les campagnes venant d'être exécutées et lors de la relecture de CSV existants.
     */
    public static InterRunSummary summarizeRunMeansMs(double[] runMeansMs) {
        if (runMeansMs == null || runMeansMs.length == 0) {
            throw new IllegalArgumentException("Aucune moyenne de série disponible.");
        }
        int k = runMeansMs.length;
        double[] sorted = runMeansMs.clone();
        Arrays.sort(sorted);

        double sum = 0.0;
        for (double v : sorted) {
            if (v < 0.0 || Double.isNaN(v) || Double.isInfinite(v)) {
                throw new IllegalArgumentException("Moyenne de série invalide : " + v);
            }
            sum += v;
        }
        double mean = sum / k;
        double median = (k % 2 == 1)
                ? sorted[k / 2]
                : (sorted[k / 2 - 1] + sorted[k / 2]) / 2.0;

        double stdDev = 0.0;
        if (k >= 2) {
            double sq = 0.0;
            for (double v : sorted) {
                double d = v - mean;
                sq += d * d;
            }
            stdDev = Math.sqrt(sq / (k - 1));
        }
        double cv = mean > 0.0 ? (stdDev / mean) * 100.0 : 0.0;

        // Dérive relative entre la première série et la dernière série (dans l'ordre chronologique)
        double firstRunMs = runMeansMs[0];
        double lastRunMs = runMeansMs[k - 1];
        double driftPercent = firstRunMs > 0.0 ? ((lastRunMs - firstRunMs) / firstRunMs) * 100.0 : 0.0;

        return new InterRunSummary(k, mean, median, sorted[0], sorted[k - 1], stdDev, cv, firstRunMs, lastRunMs, driftPercent);
    }

    /**
     * Construit un histogramme régulier en millisecondes (prêt pour l'écran Analyse de Benchmark Studio).
     */
    public static HistogramBin[] buildHistogramMs(long[] latenciesNs, int binCount) {
        if (latenciesNs == null || latenciesNs.length == 0) {
            throw new IllegalArgumentException("Échantillon vide pour l'histogramme.");
        }
        if (binCount < 1) {
            throw new IllegalArgumentException("Le nombre de classes (bins) doit être >= 1.");
        }
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (long v : latenciesNs) {
            if (v < min) min = v;
            if (v > max) max = v;
        }
        double minMs = min / NS_PER_MS;
        double maxMs = max / NS_PER_MS;

        if (max == min) {
            return new HistogramBin[]{new HistogramBin(minMs, maxMs, latenciesNs.length)};
        }

        double widthMs = (maxMs - minMs) / binCount;
        int[] counts = new int[binCount];
        for (long v : latenciesNs) {
            double ms = v / NS_PER_MS;
            int idx = (int) ((ms - minMs) / widthMs);
            if (idx >= binCount) idx = binCount - 1;
            if (idx < 0) idx = 0;
            counts[idx]++;
        }

        HistogramBin[] bins = new HistogramBin[binCount];
        for (int i = 0; i < binCount; i++) {
            double lower = minMs + i * widthMs;
            double upper = (i == binCount - 1) ? maxMs : (minMs + (i + 1) * widthMs);
            bins[i] = new HistogramBin(lower, upper, counts[i]);
        }
        return bins;
    }

    private static long nearestRank(long[] sorted, double percentile) {
        int n = sorted.length;
        int idx = Math.max(0, Math.min(n - 1, (int) Math.ceil(percentile * n) - 1));
        return sorted[idx];
    }

    public double minMs() { return minNs / NS_PER_MS; }
    public double maxMs() { return maxNs / NS_PER_MS; }
    public double meanMs() { return meanNs / NS_PER_MS; }
    public double medianMs() { return medianNs / NS_PER_MS; }
    public double p95Ms() { return p95Ns / NS_PER_MS; }
    public double p99Ms() { return p99Ns / NS_PER_MS; }
    public double stdDevMs() { return stdDevNs / NS_PER_MS; }

    /** Synthèse inter-séries sur les moyennes des séries d'une même campagne. */
    public record InterRunSummary(
            int runCount,
            double meanOfMeansMs,
            double medianOfMeansMs,
            double minRunMeanMs,
            double maxRunMeanMs,
            double stdDevAcrossRunsMs,
            double cvAcrossRunsPercent,
            double firstRunMeanMs,
            double lastRunMeanMs,
            double firstToLastDriftPercent
    ) {}

    /** Classe (intervalle) d'histogramme de distribution des latences en millisecondes. */
    public record HistogramBin(double lowerBoundMs, double upperBoundMs, int count) {}
}
