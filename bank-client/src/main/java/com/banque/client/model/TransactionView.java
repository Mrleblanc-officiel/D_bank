package com.banque.client.model;

import java.time.LocalDateTime;

/** Une ligne de l'historique. Montants en centimes. */
public record TransactionView(
        LocalDateTime date,
        String type,
        long amount,
        long balanceAfter,
        String transferId,
        String counterpartyAccountId
) {

    /** Les dépôts et virements entrants augmentent le solde. */
    public boolean isCredit() {
        return "DEPOT".equals(type) || "VIREMENT_ENTRANT".equals(type);
    }

    public String typeLabel() {
        return switch (type) {
            case "DEPOT" -> "Dépôt";
            case "RETRAIT" -> "Retrait";
            case "VIREMENT_SORTANT" -> "Virement envoyé";
            case "VIREMENT_ENTRANT" -> "Virement reçu";
            default -> type;
        };
    }

    /** Compte opposé au virement ; vide pour un dépôt/retrait classique. */
    public String counterpartyLabel() {
        if (counterpartyAccountId == null || counterpartyAccountId.isBlank()) return "—";
        return switch (type) {
            case "VIREMENT_SORTANT" -> "Vers " + counterpartyAccountId;
            case "VIREMENT_ENTRANT" -> "Depuis " + counterpartyAccountId;
            default -> "—";
        };
    }
}
