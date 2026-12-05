package com.banque.client.service;

import com.banque.client.model.AccountEventNotification;
import com.banque.grpc.AccountEvent;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import com.banque.grpc.SubscribeAccountEventsRequest;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Vérifie côté client ({@link BankGrpcClient}) le cycle complet d'abonnement, de coupure serveur
 * et de reconnexion automatique avec indicateur {@code reconnectedAfterOutage = true}, ainsi que
 * la fermeture propre lors de {@code logout()}.
 */
class BankGrpcClientReconnectTest {

    @Test
    void seReconnecteAutomatiquementApresCoupureDuFluxEtFermeProprementAuLogout() throws Exception {
        List<StreamObserver<AccountEvent>> serverObservers = new CopyOnWriteArrayList<>();
        AtomicInteger subscribeCalls = new AtomicInteger(0);

        BankServiceGrpc.BankServiceImplBase fakeService = new BankServiceGrpc.BankServiceImplBase() {
            @Override
            public void login(LoginRequest request, StreamObserver<LoginReply> observer) {
                observer.onNext(LoginReply.newBuilder()
                        .setToken("tok-reconnect")
                        .setUsername(request.getUsername())
                        .setFullName("Bob Destinataire")
                        .setExpiresInSeconds(1800)
                        .build());
                observer.onCompleted();
            }

            @Override
            public void subscribeAccountEvents(
                    SubscribeAccountEventsRequest request,
                    StreamObserver<AccountEvent> responseObserver
            ) {
                int callNum = subscribeCalls.incrementAndGet();
                if (callNum == 1) {
                    // 1er flux : s'établit puis subit une coupure réseau simulée (UNAVAILABLE)
                    responseObserver.onNext(AccountEvent.newBuilder()
                            .setEventType("SUBSCRIPTION_READY")
                            .setTimestamp("2026-12-05T04:00:00Z")
                            .build());
                    responseObserver.onError(Status.UNAVAILABLE
                            .withDescription("Coupure Wi-Fi simulée")
                            .asRuntimeException());
                } else {
                    // 2e flux (reconnexion automatique après ~1 s) : reste ouvert et reçoit un virement entrant
                    serverObservers.add(responseObserver);
                    responseObserver.onNext(AccountEvent.newBuilder()
                            .setEventType("SUBSCRIPTION_READY")
                            .setTimestamp("2026-12-05T04:00:01Z")
                            .build());
                }
            }
        };

        Server server = ServerBuilder.forPort(0).addService(fakeService).build().start();
        BlockingQueue<AccountEventNotification> received = new LinkedBlockingQueue<>();

        try (BankGrpcClient client = new BankGrpcClient("localhost", server.getPort())) {
            client.login("bob", "secret");
            client.startEventSubscription(received::offer, () -> {});

            // 1. Accusé initial (connexion initiale -> reconnectedAfterOutage = false)
            AccountEventNotification firstReady = received.poll(5, TimeUnit.SECONDS);
            assertNotNull(firstReady);
            assertTrue(firstReady.isInitialHandshake());
            assertFalse(firstReady.reconnectedAfterOutage());

            // 2. Après l'erreur UNAVAILABLE, BankGrpcClient se reconnecte automatiquement (~1 s)
            AccountEventNotification secondReady = received.poll(5, TimeUnit.SECONDS);
            assertNotNull(secondReady, "Le client doit se réabonner automatiquement après une coupure réseau");
            assertTrue(secondReady.isInitialHandshake());
            assertTrue(secondReady.reconnectedAfterOutage(),
                    "La reconnexion après coupure doit déclencher une resynchronisation de l'écran");

            // 3. Le serveur pousse un signal VIREMENT_ENTRANT sur le flux rétabli
            assertFalse(serverObservers.isEmpty());
            serverObservers.get(0).onNext(AccountEvent.newBuilder()
                    .setEventType("VIREMENT_ENTRANT")
                    .setAccountId("ACC0002")
                    .setTimestamp("2026-12-05T04:00:02Z")
                    .build());

            AccountEventNotification transferNotif = received.poll(5, TimeUnit.SECONDS);
            assertNotNull(transferNotif);
            assertTrue(transferNotif.isIncomingTransfer());
            assertEquals("ACC0002", transferNotif.accountId());

            // 4. Déconnexion volontaire : plus aucune reconnexion ne doit être lancée
            int callsBeforeLogout = subscribeCalls.get();
            client.logout();
            Thread.sleep(300);
            assertEquals(callsBeforeLogout, subscribeCalls.get());
        } finally {
            server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        }
    }
}
