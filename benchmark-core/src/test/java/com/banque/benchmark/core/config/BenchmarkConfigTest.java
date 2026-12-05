package com.banque.benchmark.core.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkConfigTest {

    @Test
    void invoqueSaisieMasqueeEtEffaceMotDePasseSansFuiteToString() throws IOException {
        AtomicBoolean prompted = new AtomicBoolean(false);
        BenchmarkConfig cfg = BenchmarkConfig.parseCli(
                new String[]{"localhost", "demo", "local-ubuntu", "--rpc", "GetHistory"},
                null,
                user -> {
                    prompted.set(true);
                    return "SecretMasque99".toCharArray();
                }
        );

        assertTrue(prompted.get());
        assertFalse(cfg.passwordPassedOnCli());
        assertEquals(RpcOperation.GET_HISTORY, cfg.operation());
        assertEquals("SecretMasque99", cfg.passwordForLogin());
        assertFalse(cfg.toString().contains("SecretMasque99"));

        cfg.clearPassword();
        assertNotEquals("SecretMasque99", cfg.passwordForLogin());
    }

    @Test
    void autoriseListAccountsSansCompteExpliciteMaisRefuseGetBalanceSansCompte() {
        BenchmarkConfig ok = BenchmarkConfig.builder()
                .host("localhost")
                .username("demo")
                .password("pw".toCharArray())
                .scenario("list-test")
                .operation(RpcOperation.LIST_ACCOUNTS)
                .accountId("")
                .build();
        assertEquals(RpcOperation.LIST_ACCOUNTS, ok.operation());

        assertThrows(IllegalArgumentException.class, () -> BenchmarkConfig.builder()
                .host("localhost")
                .username("demo")
                .password("pw".toCharArray())
                .scenario("bal-test")
                .operation(RpcOperation.GET_BALANCE)
                .accountId("   ")
                .build());
    }

    @Test
    void conserveRetrocompatibiliteQuatreEtCinqArgumentsPositionnels() throws IOException {
        BenchmarkConfig cfg = BenchmarkConfig.parseCli(
                new String[]{"127.0.0.1", "demo", "old-pw", "local-ubuntu", "custom-dir"},
                null,
                u -> fail("Ne doit pas demander le mot de passe en mode rétrocompatible")
        );
        assertTrue(cfg.passwordPassedOnCli());
        assertEquals("127.0.0.1", cfg.host());
        assertEquals(Path.of("custom-dir"), cfg.outputDirectory());
    }
}
