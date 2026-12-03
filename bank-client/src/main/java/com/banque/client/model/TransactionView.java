package com.banque.client.model;

import java.time.LocalDateTime;

/** Une ligne du tableau d'historique. Montants en centimes. */
public record TransactionView(LocalDateTime date, String type, long amount, long balanceAfter) {

    /** Un dépôt augmente le solde (affiché en vert), un retrait le diminue (en rouge). */
    public boolean isCredit() { return "DEPOT".equals(type); }

    public String typeLabel() {
        return switch (type) {
            case "DEPOT" -> "Dépôt";
            case "RETRAIT" -> "Retrait";
            default -> type;
        };
    }
}
