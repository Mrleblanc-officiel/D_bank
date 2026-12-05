package com.banque.client.config;

/**
 * Paramètres de connexion au serveur gRPC, lus depuis les propriétés système ({@code -Dbank.host},
 * {@code -Dbank.port}) ou les variables d'environnement ({@code BANK_HOST}, {@code BANK_PORT}).
 * Valeurs par défaut : {@code localhost:50051}.
 * Exemple pour tester sur deux machines :
 * <pre>
 *   ./scripts/start-client.sh 192.168.1.20
 * </pre>
 */
public final class GrpcConfig {

    private GrpcConfig() {}

    public static String host() {
        String prop = System.getProperty("bank.host");
        if (prop != null && !prop.isBlank()) {
            return prop.trim();
        }
        String env = System.getenv("BANK_HOST");
        return (env == null || env.isBlank()) ? "localhost" : env.trim();
    }

    public static int port() {
        String raw = System.getProperty("bank.port");
        if (raw == null || raw.isBlank()) {
            raw = System.getenv("BANK_PORT");
        }
        if (raw == null || raw.isBlank()) {
            return 50051;
        }
        int port;
        try {
            port = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Port gRPC invalide (BANK_PORT / -Dbank.port) : " + raw, e);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port gRPC hors bornes (1..65535) : " + port);
        }
        return port;
    }
}
