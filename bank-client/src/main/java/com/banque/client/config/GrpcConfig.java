package com.banque.client.config;

/**
 * Paramètres de connexion au serveur gRPC, lus dans l'ENVIRONNEMENT (valeurs par défaut : local).
 * Exemple pour tester sur deux machines :  BANK_HOST=192.168.1.20 mvn -pl bank-client javafx:run
 * (une variable d'environnement est héritée par le programme lancé ; une option -D de Maven ne l'est pas).
 */
public final class GrpcConfig {

    private GrpcConfig() {}

    public static String host() {
        String v = System.getenv("BANK_HOST");
        return (v == null || v.isBlank()) ? "localhost" : v;
    }

    public static int port() {
        String v = System.getenv("BANK_PORT");
        return (v == null || v.isBlank()) ? 50051 : Integer.parseInt(v);
    }
}
