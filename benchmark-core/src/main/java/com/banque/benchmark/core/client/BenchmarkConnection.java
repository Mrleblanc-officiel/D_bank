package com.banque.benchmark.core.client;

import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.config.RpcOperation;
import com.banque.grpc.AccountInfo;
import com.banque.grpc.AccountRequest;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.ListAccountsReply;
import com.banque.grpc.ListAccountsRequest;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import com.banque.grpc.Transaction;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;

import java.util.Iterator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Gère un canal gRPC HTTP/2 dédié au benchmark, l'authentification par jeton Bearer et l'invocation unitaire
 * des opérations RPC de lecture mesurées.
 *
 * <p>Séparation stricte : cette classe ne dépend pas de {@code bank-client} ni de JavaFX.
 */
public final class BenchmarkConnection implements AutoCloseable {

    private static final Metadata.Key<String> AUTHORIZATION_KEY =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    /** Résultat d'une vérification préalable de connectivité, d'authentification et d'accès au compte cible. */
    public record ProbeResult(
            boolean reachable,
            String authenticatedUsername,
            String fullName,
            long tokenExpiresInSeconds,
            List<String> ownedAccountIds,
            boolean targetAccountAccessible,
            long probeRoundTripNs
    ) {}

    private final ManagedChannel channel;
    private final int deadlineSeconds;
    private final String authenticatedUsername;
    private final String fullName;
    private final long tokenExpiresInSeconds;
    private final BankServiceGrpc.BankServiceBlockingStub authenticatedStub;
    private final AccountRequest prebuiltAccountRequest;
    private final ListAccountsRequest prebuiltListAccountsRequest;

    private BenchmarkConnection(
            ManagedChannel channel,
            int deadlineSeconds,
            LoginReply session,
            BankServiceGrpc.BankServiceBlockingStub authenticatedStub,
            String accountId
    ) {
        this.channel = channel;
        this.deadlineSeconds = deadlineSeconds;
        this.authenticatedUsername = session.getUsername();
        this.fullName = session.getFullName();
        this.tokenExpiresInSeconds = session.getExpiresInSeconds();
        this.authenticatedStub = authenticatedStub;
        this.prebuiltAccountRequest = AccountRequest.newBuilder()
                .setAccountId(accountId == null ? "" : accountId)
                .build();
        this.prebuiltListAccountsRequest = ListAccountsRequest.getDefaultInstance();
    }

    /**
     * Établit le canal gRPC, exécute {@code Login} hors chronométrage, efface immédiatement le mot de passe
     * dans {@code config}, puis vérifie que l'opération demandée répond sans erreur.
     */
    public static BenchmarkConnection connectAndVerify(BenchmarkConfig config) {
        ManagedChannel channel = ManagedChannelBuilder.forAddress(config.host(), config.port())
                .usePlaintext()
                .build();
        boolean success = false;
        try {
            BankServiceGrpc.BankServiceBlockingStub unauth = BankServiceGrpc.newBlockingStub(channel);
            LoginReply loginReply;
            try {
                loginReply = unauth
                        .withDeadlineAfter(config.deadlineSeconds(), TimeUnit.SECONDS)
                        .login(LoginRequest.newBuilder()
                                .setUsername(config.username())
                                .setPassword(config.passwordForLogin())
                                .build());
            } finally {
                config.clearPassword();
            }

            Metadata headers = new Metadata();
            headers.put(AUTHORIZATION_KEY, "Bearer " + loginReply.getToken());
            BankServiceGrpc.BankServiceBlockingStub authStub = unauth
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));

            BenchmarkConnection conn = new BenchmarkConnection(
                    channel, config.deadlineSeconds(), loginReply, authStub, config.accountId());

            // Appel de pré-vérification hors mesure : garantit que le compte existe et est autorisé
            conn.invokeConfiguredOperation(config.operation());
            success = true;
            return conn;
        } finally {
            if (!success) {
                shutdownChannel(channel);
            }
        }
    }

    /**
     * Vérifie la connexion au serveur, les identifiants et l'accès au compte de test sans lancer de campagne
     * (utilisé notamment par le futur bouton « Tester la connexion » de Benchmark Studio).
     */
    public static ProbeResult probe(
            String host,
            int port,
            String username,
            char[] password,
            String targetAccountId,
            int deadlineSeconds
    ) {
        ManagedChannel channel = ManagedChannelBuilder.forAddress(host, port)
                .usePlaintext()
                .build();
        try {
            long start = System.nanoTime();
            BankServiceGrpc.BankServiceBlockingStub unauth = BankServiceGrpc.newBlockingStub(channel);
            LoginReply session = unauth
                    .withDeadlineAfter(deadlineSeconds, TimeUnit.SECONDS)
                    .login(LoginRequest.newBuilder()
                            .setUsername(username)
                            .setPassword(new String(password))
                            .build());

            Metadata headers = new Metadata();
            headers.put(AUTHORIZATION_KEY, "Bearer " + session.getToken());
            BankServiceGrpc.BankServiceBlockingStub authStub = unauth
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));

            ListAccountsReply accountsReply = authStub
                    .withDeadlineAfter(deadlineSeconds, TimeUnit.SECONDS)
                    .listAccounts(ListAccountsRequest.getDefaultInstance());
            List<String> accountIds = accountsReply.getAccountsList().stream()
                    .map(AccountInfo::getAccountId)
                    .toList();

            boolean accessible = true;
            if (targetAccountId != null && !targetAccountId.isBlank()) {
                try {
                    authStub.withDeadlineAfter(deadlineSeconds, TimeUnit.SECONDS)
                            .getBalance(AccountRequest.newBuilder().setAccountId(targetAccountId.trim()).build());
                } catch (StatusRuntimeException e) {
                    accessible = false;
                }
            }
            long elapsed = System.nanoTime() - start;
            return new ProbeResult(
                    true,
                    session.getUsername(),
                    session.getFullName(),
                    session.getExpiresInSeconds(),
                    accountIds,
                    accessible,
                    elapsed
            );
        } finally {
            shutdownChannel(channel);
        }
    }

    /** Exécute une occurrence unique de l'opération configurée avec son délai maximal (deadline). */
    public void invokeConfiguredOperation(RpcOperation operation) {
        BankServiceGrpc.BankServiceBlockingStub callStub =
                authenticatedStub.withDeadlineAfter(deadlineSeconds, TimeUnit.SECONDS);
        switch (operation) {
            case GET_BALANCE -> callStub.getBalance(prebuiltAccountRequest);
            case LIST_ACCOUNTS -> callStub.listAccounts(prebuiltListAccountsRequest);
            case GET_HISTORY -> {
                Iterator<Transaction> stream = callStub.getHistory(prebuiltAccountRequest);
                while (stream.hasNext()) {
                    stream.next();
                }
            }
        }
    }

    public String authenticatedUsername() { return authenticatedUsername; }
    public String fullName() { return fullName; }
    public long tokenExpiresInSeconds() { return tokenExpiresInSeconds; }

    @Override
    public void close() {
        shutdownChannel(channel);
    }

    private static void shutdownChannel(ManagedChannel ch) {
        ch.shutdown();
        try {
            if (!ch.awaitTermination(5, TimeUnit.SECONDS)) {
                ch.shutdownNow();
            }
        } catch (InterruptedException e) {
            ch.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
