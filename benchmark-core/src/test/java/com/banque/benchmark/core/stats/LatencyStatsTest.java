package com.banque.benchmark.core.stats;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LatencyStatsTest {

    @Test
    void rejetteEchantillonVideOuNegatif() {
        assertThrows(IllegalArgumentException.class, () -> LatencyStats.fromNanoseconds(null));
        assertThrows(IllegalArgumentException.class, () -> LatencyStats.fromNanoseconds(new long[0]));
        assertThrows(IllegalArgumentException.class, () -> LatencyStats.fromNanoseconds(new long[]{10L, -1L}));
    }

    @Test
    void calculeCorrectementEffectifUnitairePairEtImpair() {
        LatencyStats single = LatencyStats.fromNanoseconds(new long[]{2_000_000L});
        assertEquals(2.0, single.meanMs(), 1e-6);
        assertEquals(2.0, single.medianMs(), 1e-6);
        assertEquals(0.0, single.stdDevMs(), 1e-6);

        long[] impair = {50L, 10L, 30L, 40L, 20L};
        LatencyStats sImpair = LatencyStats.fromNanoseconds(impair);
        assertArrayEquals(new long[]{50L, 10L, 30L, 40L, 20L}, impair, "Le tableau source ne doit pas être modifié");
        assertEquals(30.0, sImpair.medianNs(), 1e-6);
        assertEquals(30.0, sImpair.meanNs(), 1e-6);

        LatencyStats sPair = LatencyStats.fromNanoseconds(new long[]{40L, 10L, 30L, 20L});
        assertEquals(25.0, sPair.medianNs(), 1e-6);
    }

    @Test
    void calculePercentilesNearestRankSur1000Appels() {
        long[] mille = new long[1000];
        for (int i = 0; i < 1000; i++) {
            mille[i] = (i + 1) * 1_000L; // 1 µs .. 1000 µs
        }
        LatencyStats s = LatencyStats.fromNanoseconds(mille);
        assertEquals(950_000L, s.p95Ns());
        assertEquals(990_000L, s.p99Ns());
        assertEquals(500_500.0, s.medianNs(), 1e-6);
    }

    @Test
    void calculeSyntheseInterSeriesEtDeriveRelative() {
        // Série 1 = 2.0 ms -> Série 4 = 1.0 ms => dérive relative de -50 %
        LatencyStats.InterRunSummary sum = LatencyStats.summarizeRunMeansMs(new double[]{2.0, 1.5, 1.3, 1.0});
        assertEquals(4, sum.runCount());
        assertEquals(1.45, sum.meanOfMeansMs(), 1e-6);
        assertEquals(1.4, sum.medianOfMeansMs(), 1e-6);
        assertEquals(1.0, sum.minRunMeanMs(), 1e-6);
        assertEquals(2.0, sum.maxRunMeanMs(), 1e-6);
        assertEquals(-50.0, sum.firstToLastDriftPercent(), 1e-6);
    }

    @Test
    void construitHistogrammeSansPerdreAucunAppel() {
        long[] values = new long[100];
        for (int i = 0; i < 100; i++) {
            values[i] = (i + 1) * 100_000L; // 0.1 ms .. 10.0 ms
        }
        LatencyStats.HistogramBin[] bins = LatencyStats.buildHistogramMs(values, 10);
        assertEquals(10, bins.length);
        int totalCount = 0;
        for (LatencyStats.HistogramBin b : bins) {
            assertTrue(b.count() > 0);
            totalCount += b.count();
        }
        assertEquals(100, totalCount);
    }
}
