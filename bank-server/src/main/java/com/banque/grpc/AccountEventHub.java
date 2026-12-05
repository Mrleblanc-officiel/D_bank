package com.banque.grpc;

import io.grpc.Context;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Gestionnaire thread-safe des abonnements gRPC aux signaux d'actualisation de comptes ({@code SubscribeAccountEvents}).
 *
 * <p>Garanties de sécurité et de concurrence :
 * <ul>
 *   <li>Chaque abonnement est indexé par le {@code userId} authentifié issu du jeton (jamais par simple numéro de compte
 *       non vérifié) : un utilisateur ne peut recevoir que des signaux concernant ses propres comptes.</li>
 *   <li>Dans gRPC-Java, un {@link StreamObserver} individuel n'est <b>pas</b> thread-safe : chaque abonné possède donc
 *       son propre verrou d'émission ({@code sendLock}) pour sérialiser l'accusé initial {@code SUBSCRIPTION_READY},
 *       les publications concurrentes et la fermeture.</li>
 *   <li>Nettoyage automatique dès l'annulation du flux par le client ({@code onCancelHandler} / {@link Context.CancellationListener})
 *       ou à la moindre erreur réseau lors d'un {@code onNext}.</li>
 * </ul>
 */
public final class AccountEventHub {

    public static final String EVENT_SUBSCRIPTION_READY = "SUBSCRIPTION_READY";
    public static final String EVENT_VIREMENT_ENTRANT = "VIREMENT_ENTRANT";
    public static final String EVENT_VIREMENT_SORTANT = "VIREMENT_SORTANT";
    public static final String EVENT_DEPOT = "DEPOT";
    public static final String EVENT_RETRAIT = "RETRAIT";

    private static final class Subscriber {
        final long userId;
        final String filterAccountId; // vide = tous les comptes de cet utilisateur
        final StreamObserver<AccountEvent> observer;
        final Object sendLock = new Object();
        volatile boolean closed = false;

        Subscriber(long userId, String filterAccountId, StreamObserver<AccountEvent> observer) {
            this.userId = userId;
            this.filterAccountId = filterAccountId == null ? "" : filterAccountId.trim();
            this.observer = observer;
        }

        boolean matchesAccount(String accountId) {
            return filterAccountId.isEmpty() || filterAccountId.equals(accountId);
        }

        boolean trySend(AccountEvent event) {
            synchronized (sendLock) {
                if (closed) return false;
                if (observer instanceof ServerCallStreamObserver<?> serverObs && serverObs.isCancelled()) {
                    closed = true;
                    return false;
                }
                try {
                    observer.onNext(event);
                    return true;
                } catch (RuntimeException ex) {
                    closed = true;
                    return false;
                }
            }
        }

        void completeQuietly() {
            synchronized (sendLock) {
                if (closed) return;
                closed = true;
                try {
                    observer.onCompleted();
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private final Map<Long, CopyOnWriteArrayList<Subscriber>> subscribersByUser = new ConcurrentHashMap<>();

    /**
     * Enregistre un nouvel abonné authentifié, configure son nettoyage automatique à la déconnexion,
     * et lui envoie immédiatement un événement initial {@code SUBSCRIPTION_READY}.
     */
    public void register(long userId, String optionalAccountId, StreamObserver<AccountEvent> responseObserver) {
        Subscriber sub = new Subscriber(userId, optionalAccountId, responseObserver);

        // 1. Nettoyage dès que le client annule ou perd sa connexion TCP/HTTP2
        if (responseObserver instanceof ServerCallStreamObserver<AccountEvent> serverObs) {
            serverObs.setOnCancelHandler(() -> unregister(sub));
        }
        Context.current().addListener(context -> unregister(sub), Runnable::run);

        // 2. Enregistrement dans la table concurrente avant l'accusé initial
        subscribersByUser
                .computeIfAbsent(userId, id -> new CopyOnWriteArrayList<>())
                .add(sub);

        // 3. Accusé immédiat confirmant au client que le flux est actif (et réinitialisant son backoff de reconnexion)
        AccountEvent readyEvent = AccountEvent.newBuilder()
                .setEventType(EVENT_SUBSCRIPTION_READY)
                .setAccountId(sub.filterAccountId)
                .setTimestamp(nowIso())
                .build();
        if (!sub.trySend(readyEvent)) {
            unregister(sub);
        }
    }

    /**
     * Publie un signal d'actualisation à toutes les sessions actives de {@code targetUserId} abonnées à {@code accountId}.
     * Doit impérativement être appelé APRÈS le {@code commit} SQL de l'opération bancaire.
     */
    public void publishAfterCommit(long targetUserId, String accountId, String eventType) {
        List<Subscriber> list = subscribersByUser.get(targetUserId);
        if (list == null || list.isEmpty()) {
            return;
        }
        AccountEvent event = AccountEvent.newBuilder()
                .setEventType(eventType)
                .setAccountId(accountId == null ? "" : accountId)
                .setTimestamp(nowIso())
                .build();

        for (Subscriber sub : list) {
            if (!sub.matchesAccount(accountId)) {
                continue;
            }
            if (!sub.trySend(event)) {
                unregister(sub);
            }
        }
    }

    /** Nombre total d'abonnements actifs (utile pour le diagnostic et les tests d'intégration). */
    public int activeSubscriberCount() {
        int total = 0;
        for (List<Subscriber> list : subscribersByUser.values()) {
            total += list.size();
        }
        return total;
    }

    /** Ferme proprement tous les flux ouverts lors de l'extinction du serveur gRPC. */
    public void closeAll() {
        for (Map.Entry<Long, CopyOnWriteArrayList<Subscriber>> entry : subscribersByUser.entrySet()) {
            for (Subscriber sub : entry.getValue()) {
                sub.completeQuietly();
            }
            entry.getValue().clear();
        }
        subscribersByUser.clear();
    }

    private void unregister(Subscriber sub) {
        sub.closed = true;
        CopyOnWriteArrayList<Subscriber> list = subscribersByUser.get(sub.userId);
        if (list != null) {
            list.remove(sub);
            if (list.isEmpty()) {
                subscribersByUser.remove(sub.userId, list);
            }
        }
    }

    private static String nowIso() {
        return OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
