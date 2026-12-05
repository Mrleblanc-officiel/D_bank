package com.banque.client.model;

/**
 * Signal d'actualisation reçu depuis le flux d'abonnement gRPC {@code SubscribeAccountEvents}.
 *
 * <p>Règle de sécurité n° 11 : ce signal ne transporte volontairement ni solde ni montant.
 * L'interface doit toujours relire les comptes et l'historique auprès du serveur.
 */
public record AccountEventNotification(
        String eventType,
        String accountId,
        String timestamp,
        boolean reconnectedAfterOutage
) {
    public boolean isInitialHandshake() {
        return "SUBSCRIPTION_READY".equals(eventType);
    }

    public boolean isIncomingTransfer() {
        return "VIREMENT_ENTRANT".equals(eventType);
    }
}
