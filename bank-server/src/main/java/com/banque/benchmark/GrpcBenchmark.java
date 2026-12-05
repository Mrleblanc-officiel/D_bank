package com.banque.benchmark;

import com.banque.benchmark.core.cli.BenchmarkCli;

/**
 * Façade de rétrocompatibilité conservant le point d'entrée historique {@code com.banque.benchmark.GrpcBenchmark}.
 *
 * <p>Depuis la Phase 2, toute la logique du moteur de benchmark (configuration, connexion gRPC, exécution,
 * statistiques, export/import CSV et analyse) est centralisée dans le module indépendant {@code benchmark-core}
 * ({@link BenchmarkCli}). Conserver cette classe mince évite de casser les configurations d'exécution existantes.
 */
public final class GrpcBenchmark {

    private GrpcBenchmark() {}

    public static void main(String[] args) throws Exception {
        BenchmarkCli.main(args);
    }
}
