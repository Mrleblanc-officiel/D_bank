package com.banque.grpc;

import com.banque.auth.SessionStore;
import com.banque.auth.UserRepository;
import com.banque.db.Database;
import com.banque.service.BankService;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test d'intégration complet de la Phase 4 côté serveur (gRPC + AuthInterceptor + BankService + H2 en mémoire) :
 * - Virement A -> B : B reçoit automatiquement le signal VIREMENT_ENTRANT après commit et relit son nouveau solde.
 * - Échec / rollback (solde insuffisant) : AUCUNE notification n'est émise vers B.
 * - Sécurité : rejet sans jeton (UNAUTHENTICATED) et rejet d'abonnement au compte d'autrui (NOT_FOUND),
 *   et C (utilisateur tiers) ne reçoit jamais les événements destinés à B.
 * - Annulation client : nettoyage effectif dans AccountEventHub.
 */
class AccountEventNotificationIntegrationTest {

    private static final Metadata.Key<String> AUTH_KEY =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private static String previousJdbcUrl;
    private static Server server;
    private static ManagedChannel channel;
    private static BankGrpcService grpcService;

    @BeforeAll
    static void setUpInMemoryServer() throws Exception {
        previousJdbcUrl = System.getProperty("daobank.jdbc.url");
        System.setProperty("daobank.jdbc.url", "jdbc:h2:mem:phase4_notif_test;DB_CLOSE_DELAY=-1");

        Database.init();
        UserRepository users = new UserRepository();
        users.create("alice", "Alice A", "pw-alice".toCharArray());
        users.create("bob", "Bob B", "pw-bob".toCharArray());
        users.create("charlie", "Charlie C", "pw-charlie".toCharArray());

        long aliceId = users.findByUsername("alice").orElseThrow().id();
        long bobId = users.findByUsername("bob").orElseThrow().id();
        long charlieId = users.findByUsername("charlie").orElseThrow().id();

        try (Connection c = Database.connection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO accounts (id, owner_id, balance) VALUES (?, ?, ?)")) {
            ps.setString(1, "ACC_A"); ps.setLong(2, aliceId); ps.setLong(3, 500_000L); ps.executeUpdate();
            ps.setString(1, "ACC_B"); ps.setLong(2, bobId); ps.setLong(3, 100_000L); ps.executeUpdate();
            ps.setString(1, "ACC_C"); ps.setLong(2, charlieId); ps.setLong(3, 50_000L); ps.executeUpdate();
        }

        SessionStore sessions = new SessionStore();
        grpcService = new BankGrpcService(new BankService(), users, sessions);
        server = ServerBuilder.forPort(0)
                .addService(ServerInterceptors.intercept(grpcService, new AuthInterceptor(sessions)))
                .build()
                .start();

        channel = ManagedChannelBuilder.forAddress("localhost", server.getPort())
                .usePlaintext()
                .build();
    }

    @AfterAll
    static void tearDown() throws Exception {
        if (channel != null) {
            channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        }
        if (server != null) {
            grpcService.eventHub().closeAll();
            server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        }
        if (previousJdbcUrl == null) {
            System.clearProperty("daobank.jdbc.url");
        } else {
            System.setProperty("daobank.jdbc.url", previousJdbcUrl);
        }
    }

    private static Metadata authHeaders(String username, String password) {
        LoginReply reply = BankServiceGrpc.newBlockingStub(channel)
                .login(LoginRequest.newBuilder().setUsername(username).setPassword(password).build());
        Metadata h = new Metadata();
        h.put(AUTH_KEY, "Bearer " + reply.getToken());
        return h;
    }

    @Test
    void virementDeAliceVersBobNotifieBobApresCommitSansNotifierCharlieNiSurRollback() throws Exception {
        Metadata aliceHeaders = authHeaders("alice", "pw-alice");
        Metadata bobHeaders = authHeaders("bob", "pw-bob");
        Metadata charlieHeaders = authHeaders("charlie", "pw-charlie");

        var aliceBlocking = BankServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(aliceHeaders));
        var bobBlocking = BankServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(bobHeaders));
        var bobAsync = BankServiceGrpc.newStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(bobHeaders));
        var charlieAsync = BankServiceGrpc.newStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(charlieHeaders));

        BlockingQueue<AccountEvent> bobEvents = new LinkedBlockingQueue<>();
        BlockingQueue<AccountEvent> charlieEvents = new LinkedBlockingQueue<>();

        Context.CancellableContext bobCtx = Context.ROOT.withCancellation();
        Context.CancellableContext charlieCtx = Context.ROOT.withCancellation();

        try {
            bobCtx.run(() -> bobAsync.subscribeAccountEvents(
                    SubscribeAccountEventsRequest.getDefaultInstance(),
                    queueObserver(bobEvents)));
            charlieCtx.run(() -> charlieAsync.subscribeAccountEvents(
                    SubscribeAccountEventsRequest.getDefaultInstance(),
                    queueObserver(charlieEvents)));

            // 1. Les deux abonnés reçoivent d'abord SUBSCRIPTION_READY
            AccountEvent bobReady = bobEvents.poll(5, TimeUnit.SECONDS);
            AccountEvent charlieReady = charlieEvents.poll(5, TimeUnit.SECONDS);
            assertNotNull(bobReady);
            assertNotNull(charlieReady);
            assertEquals(AccountEventHub.EVENT_SUBSCRIPTION_READY, bobReady.getEventType());

            // 2. Tentative de virement invalide (solde insuffisant -> rollback SQL) : Bob ne doit RIEN recevoir
            StatusRuntimeException failedTransfer = assertThrows(StatusRuntimeException.class, () ->
                    aliceBlocking.transfer(TransferRequest.newBuilder()
                            .setFromAccount("ACC_A")
                            .setToAccount("ACC_B")
                            .setAmount(999_999_999L)
                            .build()));
            assertEquals(Status.Code.FAILED_PRECONDITION, failedTransfer.getStatus().getCode());
            assertNull(bobEvents.poll(250, TimeUnit.MILLISECONDS),
                    "Aucune notification ne doit être publiée lorsqu'un virement échoue (rollback)");

            // 3. Virement valide de 750,00 (75 000 centimes) d'Alice vers Bob
            aliceBlocking.transfer(TransferRequest.newBuilder()
                    .setFromAccount("ACC_A")
                    .setToAccount("ACC_B")
                    .setAmount(75_000L)
                    .build());

            AccountEvent notifBob = bobEvents.poll(5, TimeUnit.SECONDS);
            assertNotNull(notifBob, "Bob doit recevoir le signal d'actualisation dès le commit du virement");
            assertEquals(AccountEventHub.EVENT_VIREMENT_ENTRANT, notifBob.getEventType());
            assertEquals("ACC_B", notifBob.getAccountId());

            // À la réception du signal, Bob relit la vérité auprès du serveur : le nouveau solde commité est garanti
            long updatedBobBalance = bobBlocking.getBalance(
                    AccountRequest.newBuilder().setAccountId("ACC_B").build()).getBalance();
            assertEquals(175_000L, updatedBobBalance);

            // 4. Charlie (utilisateur tiers) ne doit recevoir AUCUN événement concernant le virement A -> B
            assertNull(charlieEvents.poll(250, TimeUnit.MILLISECONDS),
                    "Un tiers ne doit jamais recevoir les événements d'un autre utilisateur");

        } finally {
            bobCtx.cancel(null);
            charlieCtx.cancel(null);
        }

        // 5. Après l'annulation des flux clients, le serveur nettoie ses abonnés actifs
        long deadline = System.currentTimeMillis() + 3_000L;
        while (grpcService.eventHub().activeSubscriberCount() > 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(40);
        }
        assertEquals(0, grpcService.eventHub().activeSubscriberCount(),
                "Les abonnements annulés doivent être nettoyés côté serveur");
    }

    @Test
    void refuseAbonnementSansJetonEtRefuseAbonnementAuCompteDAutrui() throws Exception {
        // 1. Sans jeton -> UNAUTHENTICATED via AuthInterceptor
        CountDownLatch unauthLatch = new CountDownLatch(1);
        AtomicReference<Status> unauthStatus = new AtomicReference<>();
        BankServiceGrpc.newStub(channel).subscribeAccountEvents(
                SubscribeAccountEventsRequest.getDefaultInstance(),
                errorCapturingObserver(unauthStatus, unauthLatch));
        assertTrue(unauthLatch.await(5, TimeUnit.SECONDS));
        assertEquals(Status.Code.UNAUTHENTICATED, unauthStatus.get().getCode());

        // 2. Alice tente de s'abonner spécifiquement au compte ACC_B de Bob -> NOT_FOUND
        Metadata aliceHeaders = authHeaders("alice", "pw-alice");
        var aliceAsync = BankServiceGrpc.newStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(aliceHeaders));

        CountDownLatch notFoundLatch = new CountDownLatch(1);
        AtomicReference<Status> notFoundStatus = new AtomicReference<>();
        aliceAsync.subscribeAccountEvents(
                SubscribeAccountEventsRequest.newBuilder().setAccountId("ACC_B").build(),
                errorCapturingObserver(notFoundStatus, notFoundLatch));
        assertTrue(notFoundLatch.await(5, TimeUnit.SECONDS));
        assertEquals(Status.Code.NOT_FOUND, notFoundStatus.get().getCode());
    }

    private static StreamObserver<AccountEvent> queueObserver(BlockingQueue<AccountEvent> queue) {
        return new StreamObserver<>() {
            @Override public void onNext(AccountEvent value) { queue.offer(value); }
            @Override public void onError(Throwable t) {}
            @Override public void onCompleted() {}
        };
    }

    private static StreamObserver<AccountEvent> errorCapturingObserver(
            AtomicReference<Status> statusOut, CountDownLatch latch) {
        return new StreamObserver<>() {
            @Override public void onNext(AccountEvent value) {}
            @Override public void onError(Throwable t) {
                statusOut.set(Status.fromThrowable(t));
                latch.countDown();
            }
            @Override public void onCompleted() { latch.countDown(); }
        };
    }
}
