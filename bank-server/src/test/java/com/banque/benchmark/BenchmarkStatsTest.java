package com.banque.benchmark;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkStatsTest {

    @Test
    void rejetteEchantillonVideOuNul() {
        assertThrows(IllegalArgumentException.class, () -> BenchmarkStats.fromNanoseconds(null));
        assertThrows(IllegalArgumentException.class, () -> BenchmarkStats.fromNanoseconds(new long[0]));
    }

    @Test
    void rejetteLatenceNegative() {
        assertThrows(IllegalArgumentException.class,
                () -> BenchmarkStats.fromNanoseconds(new long[]{100L, -5L, 200L}));
    }

    @Test
    void calculeCorrectementPourUnSeulAppel() {
        BenchmarkStats s = BenchmarkStats.fromNanoseconds(new long[]{1_500_000L});
        assertEquals(1, s.count());
        assertEquals(1_500_000L, s.minNs());
        assertEquals(1_500_000L, s.maxNs());
        assertEquals(1_500_000.0, s.meanNs(), 1e-6);
        assertEquals(1_500_000.0, s.medianNs(), 1e-6);
        assertEquals(1_500_000L, s.p95Ns());
        assertEquals(0.0, s.stdDevNs(), 1e-6);
        assertEquals(1.5, s.meanMs(), 1e-6);
    }

    @Test
    void calculeMedianePourEffectifImpair() {
        // Non trié volontairement : 10, 50, 20, 40, 30 -> trié : 10, 20, 30, 40, 50 -> médiane = 30
        long[] original = {10L, 50L, 20L, 40L, 30L};
        BenchmarkStats s = BenchmarkStats.fromNanoseconds(original);

        assertArrayEquals(new long[]{10L, 50L, 20L, 40L, 30L}, original, "Le tableau d'entrée ne doit pas être muté");
        assertEquals(5, s.count());
        assertEquals(10L, s.minNs());
        assertEquals(50L, s.maxNs());
        assertEquals(30.0, s.meanNs(), 1e-6);
        assertEquals(30.0, s.medianNs(), 1e-6);
        assertEquals(50L, s.p95Ns()); // ceil(0.95 * 5) - 1 = 5 - 1 = 4 -> 50
    }

    @Test
    void calculeMedianePourEffectifPair() {
        // 10, 20, 30, 40 -> médiane = (20 + 30) / 2 = 25.0
        BenchmarkStats s = BenchmarkStats.fromNanoseconds(new long[]{40L, 10L, 30L, 20L});
        assertEquals(4, s.count());
        assertEquals(25.0, s.meanNs(), 1e-6);
        assertEquals(25.0, s.medianNs(), 1e-6);
    }

    @Test
    void calculeP95RangLePlusProcheSur20Et1000Valeurs() {
        long[] vingt = new long[20];
        for (int i = 0; i < 20; i++) {
            vingt[i] = (i + 1) * 100L; // 100 .. 2000
        }
        BenchmarkStats s20 = BenchmarkStats.fromNanoseconds(vingt);
        // ceil(0.95 * 20) - 1 = 19 - 1 = 18 -> 19e valeur = 1900
        assertEquals(1900L, s20.p95Ns());

        long[] mille = new long[1000];
        for (int i = 0; i < 1000; i++) {
            mille[i] = i + 1; // 1 .. 1000
        }
        BenchmarkStats s1000 = BenchmarkStats.fromNanoseconds(mille);
        // ceil(0.95 * 1000) - 1 = 949 -> valeur 950 ; médiane = (500 + 501) / 2 = 500.5
        assertEquals(950L, s1000.p95Ns());
        assertEquals(500.5, s1000.medianNs(), 1e-6);
        assertEquals(500.5, s1000.meanNs(), 1e-6);
        assertEquals(1L, s1000.minNs());
        assertEquals(1000L, s1000.maxNs());
    }

    @Test
    void calculeEcartTypeEtCoefficientDeVariation() {
        // Échantillon {2, 4, 4, 4, 5, 5, 7, 9} : moyenne = 5, somme carrés écarts = 32
        // Variance d'échantillon (n-1 = 7) = 32/7 -> stdDev = sqrt(32/7) ≈ 2.1380899
        BenchmarkStats s = BenchmarkStats.fromNanoseconds(new long[]{2, 4, 4, 4, 5, 5, 7, 9});
        double expectedStd = Math.sqrt(32.0 / 7.0);
        assertEquals(5.0, s.meanNs(), 1e-6);
        assertEquals(expectedStd, s.stdDevNs(), 1e-6);
        assertEquals((expectedStd / 5.0) * 100.0, s.cvPercent(), 1e-6);
    }
}
