package com.banque.benchmark.core.config;

/**
 * Opérations gRPC de lecture supportées par le moteur de benchmark sans altération des soldes ni de l'historique.
 *
 * <p>Limitation méthodologique volontaire : le benchmark de latence répète des milliers d'appels.
 * Mesurer des opérations d'écriture ({@code Deposit}, {@code Withdraw}, {@code Transfer}) dans une boucle de
 * 20 000 appels modifierait l'état de la base H2 (grossissement de la table {@code transactions}, épuisement
 * de solde) et mélangerait dérive d'état et latence RPC. Seules des opérations idempotentes en lecture sont
 * donc exposées ici.
 */
public enum RpcOperation {

    GET_BALANCE("BankService/GetBalance", "GetBalance (unary, lecture du solde d'un compte)", true),
    LIST_ACCOUNTS("BankService/ListAccounts", "ListAccounts (unary, liste des comptes de l'utilisateur)", false),
    GET_HISTORY("BankService/GetHistory", "GetHistory (server streaming fini, lecture complète du flux)", true);

    private final String grpcMethodName;
    private final String descriptionFr;
    private final boolean requiresAccountId;

    RpcOperation(String grpcMethodName, String descriptionFr, boolean requiresAccountId) {
        this.grpcMethodName = grpcMethodName;
        this.descriptionFr = descriptionFr;
        this.requiresAccountId = requiresAccountId;
    }

    public String grpcMethodName() { return grpcMethodName; }
    public String descriptionFr() { return descriptionFr; }
    public boolean requiresAccountId() { return requiresAccountId; }

    public static RpcOperation fromCliValue(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Nom d'opération RPC vide.");
        }
        String normalized = raw.trim().toUpperCase().replace('-', '_');
        return switch (normalized) {
            case "GET_BALANCE", "GETBALANCE", "BALANCE" -> GET_BALANCE;
            case "LIST_ACCOUNTS", "LISTACCOUNTS", "ACCOUNTS" -> LIST_ACCOUNTS;
            case "GET_HISTORY", "GETHISTORY", "HISTORY" -> GET_HISTORY;
            default -> throw new IllegalArgumentException(
                    "Opération RPC inconnue : '" + raw + "' (valeurs acceptées : GetBalance, ListAccounts, GetHistory).");
        };
    }
}
