package com.banque.client.service;

import com.banque.client.model.AccountEventNotification;
import com.banque.client.model.AccountView;
import com.banque.client.model.TransactionView;
import com.banque.grpc.AccountEvent;
import com.banque.grpc.AccountRequest;
import com.banque.grpc.AmountRequest;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.ListAccountsRequest;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import com.banque.grpc.SubscribeAccountEventsRequest;
import com.banque.grpc.Transaction;
import com.banque.grpc.TransferRequest;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;

import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Seule classe du client qui connaît gRPC : les écrans (contrôleurs) passent par elle et ne voient
 * jamais de canal, de stub ni de jeton. Un seul exemplaire pour toute l'application.
 *
 * <p>ATTENTION : les méthodes d'opérations (login, listAccounts, deposit...) BLOQUENT jusqu'à la réponse
 * du serveur. Elles ne doivent JAMAIS être appelées depuis le thread de l'interface : les contrôleurs les
 * lancent dans une tâche de fond ({@code javafx.concurrent.Task}).
 *
 * <p>Abonnement temps réel (Phase 4) : {@link #startEventSubscription(Consumer, Runnable)} ouvre un flux
 * asynchrone non bloquant vers {@code SubscribeAccountEvents} avec reconnexion automatique exponentielle
 * en cas de coupure réseau temporaire et fermeture propre à la déconnexion.
 */
public class BankGrpcClient implements AutoCloseable {

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private static final long INITIAL_RECONNECT_DELAY_MS = 1_000L;
    private static final long MAX_RECONNECT_DELAY_MS = 15_000L;

    private final ManagedChannel channel; // la connexion réseau (HTTP/2), réutilisée pour tous les appels
    private final ScheduledExecutorService reconnectScheduler;

    private volatile BankServiceGrpc.BankServiceBlockingStub authenticatedStub; // null tant qu'on n'est pas connecté
    private volatile BankServiceGrpc.BankServiceStub authenticatedAsyncStub;    // stub non bloquant pour l'abonnement
    private volatile String fullName;

    // État du flux d'abonnement aux événements de comptes
    private final Object subscriptionLock = new Object();
    private Context.CancellableContext activeSubscriptionContext;
    private ScheduledFuture<?> pendingReconnectTask;
    private boolean subscriptionWanted = false;
    private boolean hadDisconnectSinceStart = false;
    private final AtomicInteger reconnectAttempt = new AtomicInteger(0);

    public BankGrpcClient(String host, int port) {
        // usePlaintext() = pas de TLS : le mot de passe circule en clair (acceptable en local, à corriger plus tard)
        this.channel = ManagedChannelBuilder.forAddress(host, port).usePlaintext().build();
        this.reconnectScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "daobank-event-reconnect");
            t.setDaemon(true);
            return t;
        });
    }

    /** Se connecte ; en cas d'échec lève StatusRuntimeException (UNAUTHENTICATED, UNAVAILABLE, ...). */
    public LoginReply login(String username, String password) {
        stopEventSubscription();
        LoginReply reply = BankServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(10, TimeUnit.SECONDS) // sans délai maximum, un serveur muet bloquerait indéfiniment
                .login(LoginRequest.newBuilder().setUsername(username).setPassword(password).build());

        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Bearer " + reply.getToken());
        var attachAuth = MetadataUtils.newAttachHeadersInterceptor(headers);

        // Ces stubs joignent automatiquement le jeton à CHAQUE appel suivant
        this.authenticatedStub = BankServiceGrpc.newBlockingStub(channel).withInterceptors(attachAuth);
        this.authenticatedAsyncStub = BankServiceGrpc.newStub(channel).withInterceptors(attachAuth);
        this.fullName = reply.getFullName();
        return reply;
    }

    /** Ferme l'abonnement temps réel et oublie le jeton côté client. */
    public void logout() {
        stopEventSubscription();
        this.authenticatedStub = null;
        this.authenticatedAsyncStub = null;
        this.fullName = null;
    }

    public boolean isLoggedIn() { return authenticatedStub != null; }

    public String fullName() { return fullName; }

    /** Stub authentifié bloquant, pour les opérations ponctuelles (solde, dépôt...). */
    public BankServiceGrpc.BankServiceBlockingStub stub() {
        BankServiceGrpc.BankServiceBlockingStub s = authenticatedStub;
        if (s == null) throw new IllegalStateException("Non connecté");
        return s;
    }

    /** Les comptes de l'utilisateur connecté (le serveur les déduit du jeton). Bloquant. */
    public List<AccountView> listAccounts() {
        return stub().withDeadlineAfter(10, TimeUnit.SECONDS)
                .listAccounts(ListAccountsRequest.getDefaultInstance())
                .getAccountsList().stream()
                .map(a -> new AccountView(a.getAccountId(), a.getBalance()))
                .toList();
    }

    /** Dépose `cents` centimes sur le compte. Renvoie le NOUVEAU solde (celui du serveur). Bloquant. */
    public long deposit(String accountId, long cents) {
        return stub().withDeadlineAfter(10, TimeUnit.SECONDS)
                .deposit(AmountRequest.newBuilder().setAccountId(accountId).setAmount(cents).build())
                .getBalance();
    }

    /** Retire `cents` centimes du compte. Renvoie le nouveau solde. Refus (FAILED_PRECONDITION) si solde insuffisant. */
    public long withdraw(String accountId, long cents) {
        return stub().withDeadlineAfter(10, TimeUnit.SECONDS)
                .withdraw(AmountRequest.newBuilder().setAccountId(accountId).setAmount(cents).build())
                .getBalance();
    }

    /**
     * Virement de fromAccount (doit vous appartenir) vers toAccount (n'importe quel compte existant).
     * Le serveur fait les deux écritures dans UNE transaction SQL : tout ou rien. En cas de refus,
     * une StatusRuntimeException est levée (solde insuffisant, compte introuvable...).
     */
    public void transfer(String fromAccount, String toAccount, long cents) {
        stub().withDeadlineAfter(10, TimeUnit.SECONDS)
                .transfer(TransferRequest.newBuilder()
                        .setFromAccount(fromAccount).setToAccount(toAccount).setAmount(cents).build());
    }

    /**
     * Lit l'historique en FLUX : le serveur envoie les transactions une par une, et on les remet
     * à onTransaction au fur et à mesure. Retourner false depuis onTransaction arrête la lecture.
     * Bloquant jusqu'à la fin du flux (le délai de 10 s nettoie un flux abandonné).
     */
    public void streamHistory(String accountId, Predicate<TransactionView> onTransaction) {
        Context.CancellableContext callCtx = Context.current().withCancellation();
        try {
            callCtx.run(() -> {
                Iterator<Transaction> flux = stub().withDeadlineAfter(10, TimeUnit.SECONDS)
                        .getHistory(AccountRequest.newBuilder().setAccountId(accountId).build());
                while (flux.hasNext()) {
                    Transaction t = flux.next();
                    // On convertit ici : les écrans ne manipulent jamais les classes gRPC
                    boolean continuer = onTransaction.test(new TransactionView(
                            LocalDateTime.parse(t.getDate()), t.getType(), t.getAmount(), t.getBalanceAfter(),
                            t.getTransferId(), t.getCounterpartyAccountId()));
                    if (!continuer) {
                        // Annule immédiatement le flux gRPC sous-jacent côté réseau
                        callCtx.cancel(null);
                        return;
                    }
                }
            });
        } finally {
            callCtx.close();
        }
    }

    /**
     * Démarre en arrière-plan l'abonnement permanent aux événements des comptes de l'utilisateur connecté,
     * avec reconnexion automatique en cas d'interruption réseau.
     *
     * @param onEvent           appelé sur un thread gRPC d'arrière-plan à chaque signal serveur
     * @param onSessionExpired  appelé si le serveur rejette l'abonnement avec {@code UNAUTHENTICATED} (jeton expiré)
     */
    public void startEventSubscription(
            Consumer<AccountEventNotification> onEvent,
            Runnable onSessionExpired
    ) {
        synchronized (subscriptionLock) {
            stopEventSubscriptionLocked();
            if (authenticatedAsyncStub == null) {
                throw new IllegalStateException("Impossible de s'abonner sans être connecté.");
            }
            subscriptionWanted = true;
            hadDisconnectSinceStart = false;
            reconnectAttempt.set(0);
            openSubscriptionStreamLocked(onEvent, onSessionExpired);
        }
    }

    /** Ferme proprement le flux d'abonnement actif et annule toute tentative de reconnexion planifiée. */
    public void stopEventSubscription() {
        synchronized (subscriptionLock) {
            stopEventSubscriptionLocked();
        }
    }

    private void stopEventSubscriptionLocked() {
        subscriptionWanted = false;
        if (pendingReconnectTask != null) {
            pendingReconnectTask.cancel(false);
            pendingReconnectTask = null;
        }
        if (activeSubscriptionContext != null) {
            activeSubscriptionContext.cancel(null);
            activeSubscriptionContext = null;
        }
    }

    private void openSubscriptionStreamLocked(
            Consumer<AccountEventNotification> onEvent,
            Runnable onSessionExpired
    ) {
        BankServiceGrpc.BankServiceStub asyncStub = this.authenticatedAsyncStub;
        if (!subscriptionWanted || asyncStub == null) {
            return;
        }

        Context.CancellableContext streamCtx = Context.ROOT.withCancellation();
        this.activeSubscriptionContext = streamCtx;
        AtomicBoolean terminated = new AtomicBoolean(false);

        streamCtx.run(() -> asyncStub.subscribeAccountEvents(
                SubscribeAccountEventsRequest.getDefaultInstance(),
                new StreamObserver<>() {
                    @Override
                    public void onNext(AccountEvent event) {
                        boolean wasReconnecting;
                        synchronized (subscriptionLock) {
                            if (!subscriptionWanted || streamCtx != activeSubscriptionContext) {
                                return;
                            }
                            wasReconnecting = hadDisconnectSinceStart && "SUBSCRIPTION_READY".equals(event.getEventType());
                            if ("SUBSCRIPTION_READY".equals(event.getEventType())) {
                                reconnectAttempt.set(0);
                                hadDisconnectSinceStart = false;
                            }
                        }
                        if (onEvent != null) {
                            onEvent.accept(new AccountEventNotification(
                                    event.getEventType(),
                                    event.getAccountId(),
                                    event.getTimestamp(),
                                    wasReconnecting
                            ));
                        }
                    }

                    @Override
                    public void onError(Throwable t) {
                        if (!terminated.compareAndSet(false, true)) return;
                        Status status = Status.fromThrowable(t);
                        if (status.getCode() == Status.Code.CANCELLED) {
                            return; // fermeture volontaire côté client
                        }
                        if (status.getCode() == Status.Code.UNAUTHENTICATED) {
                            stopEventSubscription();
                            if (onSessionExpired != null) {
                                onSessionExpired.run();
                            }
                            return;
                        }
                        scheduleReconnect(onEvent, onSessionExpired);
                    }

                    @Override
                    public void onCompleted() {
                        if (!terminated.compareAndSet(false, true)) return;
                        // Si le serveur redémarre et clôt proprement ses flux, on tente de se réabonner
                        scheduleReconnect(onEvent, onSessionExpired);
                    }
                }
        ));
    }

    private void scheduleReconnect(
            Consumer<AccountEventNotification> onEvent,
            Runnable onSessionExpired
    ) {
        synchronized (subscriptionLock) {
            if (!subscriptionWanted || authenticatedAsyncStub == null || reconnectScheduler.isShutdown()) {
                return;
            }
            hadDisconnectSinceStart = true;
            int attempt = reconnectAttempt.getAndIncrement();
            long delayMs = Math.min(MAX_RECONNECT_DELAY_MS, INITIAL_RECONNECT_DELAY_MS * (1L << Math.min(attempt, 4)));

            if (pendingReconnectTask != null) {
                pendingReconnectTask.cancel(false);
            }
            pendingReconnectTask = reconnectScheduler.schedule(() -> {
                synchronized (subscriptionLock) {
                    pendingReconnectTask = null;
                    if (subscriptionWanted && authenticatedAsyncStub != null) {
                        openSubscriptionStreamLocked(onEvent, onSessionExpired);
                    }
                }
            }, delayMs, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void close() {
        stopEventSubscription();
        reconnectScheduler.shutdownNow();
        channel.shutdown();
        try {
            channel.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
