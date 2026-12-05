package com.banque;

import com.banque.benchmark.GrpcBenchmark;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vérifie que la façade de rétrocompatibilité {@code com.banque.benchmark.GrpcBenchmark} délègue bien
 * vers le moteur {@code benchmark-core}.
 */
class GrpcBenchmarkFacadeTest {

    @Test
    void afficheAideViaBenchmarkCore() throws Exception {
        PrintStream originalOut = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
            GrpcBenchmark.main(new String[]{"--help"});
        } finally {
            System.setOut(originalOut);
        }
        String output = buffer.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("saisie masquée"));
        assertTrue(output.contains("--warmup"));
    }
}
