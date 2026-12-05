package com.banque.benchmark;

import java.util.Arrays;

/**
 * Calcul des indicateurs statistiques descriptifs sur un échantillon de latences en nanosecondes.
 *
 * <p>Conventions retenues et documentées :
 * <ul>
 *   <li><b>Médiane</b> : élément central si l'effectif {@code n} est impair ({@code sorted[n/2]}),
 *       ou moyenne arithmétique des deux éléments centraux si {@code n} est pair.</li>
 *   <li><b>p95 (percentile 95)</b> : méthode du rang le plus proche (<i>nearest-rank</i>),
 *       indice {@code ceil(0,95 * n) - 1} sur le tableau trié. Pour {@code n = 1000}, indice {@code 949}
 *       (950e valeur triée).</li>
 *   <li><b>Écart-type</b> : écart-type d'échantillon corrigé ({@code n - 1}, Bessel) lorsque {@code n >= 2},
 *       {@code 0.0} pour {@code n = 1}.</li>
 *   <li><b>Coefficient de variation (CV %)</b> : {@code (écart-type / moyenne) * 100}, utile pour quantifier
 *       la dispersion relative au sein d'une série ou entre les moyennes de plusieurs séries.</li>
 * </ul>
 */
public record BenchmarkStats(
        int count,
        long minNs,
        long maxNs,
        double meanNs,
        double medianNs,
        long p95Ns,
        double stdDevNs,
        double cvPercent
) {

    private static final double NS_PER_MS = 1_000_000.0;

    /**
     * Calcule les statistiques à partir d'un tableau de mesures en nanosecondes (non modifié).
     *
     * @param values tableau non nul et non vide de mesures positives ou nulles
     * @return statistiques descriptives en nanosecondes
     */
    public static BenchmarkStats fromNanoseconds(long[] values) {
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("L'échantillon de mesures ne peut pas être vide.");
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

        double median;
        if (n % 2 == 1) {
            median = sorted[n / 2];
        } else {
            median = (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
        }

        int p95Index = Math.max(0, Math.min(n - 1, (int) Math.ceil(0.95 * n) - 1));
        long p95 = sorted[p95Index];

        double stdDev = 0.0;
        if (n >= 2) {
            double varianceSum = 0.0;
            for (long v : sorted) {
                double diff = v - mean;
                varianceSum += diff * diff;
            }
            stdDev = Math.sqrt(varianceSum / (n - 1));
        }

        double cv = mean > 0.0 ? (stdDev / mean) * 100.0 : 0.0;
        return new BenchmarkStats(n, sorted[0], sorted[n - 1], mean, median, p95, stdDev, cv);
    }

    /**
     * Synthétise la variation inter-séries à partir des moyennes (en nanosecondes) de chaque série achevée.
     */
    public static BenchmarkStats acrossRunMeans(double[] runMeanNs) {
        if (runMeanNs == null || runMeanNs.length == 0) {
            throw new IllegalArgumentException("Aucune série achevée à synthétiser.");
        }
        long[] rounded = new long[runMeanNs.length];
        for (int i = 0; i < runMeanNs.length; i++) {
            rounded[i] = Math.round(runMeanNs[i]);
        }
        return fromNanoseconds(rounded);
    }

    public double minMs() { return minNs / NS_PER_MS; }
    public double maxMs() { return maxNs / NS_PER_MS; }
    public double meanMs() { return meanNs / NS_PER_MS; }
    public double medianMs() { return medianNs / NS_PER_MS; }
    public double p95Ms() { return p95Ns / NS_PER_MS; }
    public double stdDevMs() { return stdDevNs / NS_PER_MS; }
}
