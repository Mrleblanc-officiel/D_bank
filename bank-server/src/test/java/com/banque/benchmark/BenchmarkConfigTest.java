package com.banque.benchmark;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkConfigTest {

    @Test
    void utiliseSaisieMasqueeParDefautSurTroisArgumentsPositionnels() throws IOException {
        AtomicBoolean promptCalled = new AtomicBoolean(false);
        BenchmarkConfig cfg = BenchmarkConfig.parse(
                new String[]{"localhost", "demo", "local-ubuntu"},
                null,
                user -> {
                    promptCalled.set(true);
                    assertEquals("demo", user);
                    return "secret-masque".toCharArray();
                }
        );

        assertTrue(promptCalled.get(), "La saisie masquée doit être invoquée quand aucun mot de passe n'est fourni");
        assertFalse(cfg.passwordPassedOnCli());
        assertEquals("localhost", cfg.host());
        assertEquals(50051, cfg.port());
        assertEquals("demo", cfg.username());
        assertEquals("secret-masque", cfg.passwordAsString());
        assertEquals("local-ubuntu", cfg.scenario());
        assertEquals(3000, cfg.warmupCalls());
        assertEquals(1000, cfg.callsPerRun());
        assertEquals(5, cfg.runs());
        assertEquals("ACC0001", cfg.accountId());
        assertEquals(Path.of("benchmark-results"), cfg.outputDirectory());

        assertFalse(cfg.toString().contains("secret-masque"), "toString() ne doit jamais exposer le mot de passe");
        cfg.clearPassword();
        assertNotEquals("secret-masque", cfg.passwordAsString(), "clearPassword() doit effacer le tampon mémoire");
    }

    @Test
    void accepteOptionsNommeesEtVariableEnvironnement() throws IOException {
        BenchmarkConfig cfg = BenchmarkConfig.parse(
                new String[]{
                        "--host", "192.168.1.20",
                        "--port", "50052",
                        "--user", "demo",
                        "--scenario", "wifi ubuntu/windows",
                        "--warmup", "500",
                        "--calls", "200",
                        "--runs", "3",
                        "--account", "ACC0003",
                        "--deadline-sec", "8",
                        "--server-state", "froid",
                        "--out", "custom-out"
                },
                "env-secret",
                user -> fail("Le prompt ne doit pas être appelé si DAOBANK_BENCH_PASSWORD est renseigné")
        );

        assertEquals("192.168.1.20", cfg.host());
        assertEquals(50052, cfg.port());
        assertEquals("wifi_ubuntu_windows", cfg.scenario());
        assertEquals(500, cfg.warmupCalls());
        assertEquals(200, cfg.callsPerRun());
        assertEquals(3, cfg.runs());
        assertEquals("ACC0003", cfg.accountId());
        assertEquals(8, cfg.deadlineSeconds());
        assertEquals("froid", cfg.serverState());
        assertEquals(Path.of("custom-out"), cfg.outputDirectory());
        assertFalse(cfg.passwordPassedOnCli());
    }

    @Test
    void conserveRetrocompatibiliteQuatreEtCinqArgumentsAvecIndicateurAvertissement() throws IOException {
        BenchmarkConfig cfg = BenchmarkConfig.parse(
                new String[]{"localhost", "demo", "legacy-pw", "local-ubuntu", "out-dir"},
                null,
                user -> fail("Le prompt ne doit pas être appelé en mode rétrocompatible")
        );

        assertTrue(cfg.passwordPassedOnCli());
        assertEquals("legacy-pw", cfg.passwordAsString());
        assertEquals(Path.of("out-dir"), cfg.outputDirectory());
    }

    @Test
    void rejetteValeursInvalides() {
        assertThrows(IllegalArgumentException.class, () -> BenchmarkConfig.parse(
                new String[]{"--host", "localhost", "--user", "demo", "--scenario", "s", "--calls", "0"},
                "pw", u -> "pw".toCharArray()
        ));
        assertThrows(IllegalArgumentException.class, () -> BenchmarkConfig.parse(
                new String[]{"--host", "localhost", "--user", "demo", "--scenario", "s", "--port", "70000"},
                "pw", u -> "pw".toCharArray()
        ));
    }
}
