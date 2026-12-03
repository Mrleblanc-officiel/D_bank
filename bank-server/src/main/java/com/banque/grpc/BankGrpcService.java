package com.banque.grpc;

import com.banque.auth.SessionStore;
import com.banque.auth.User;
import com.banque.auth.UserRepository;
import com.banque.model.AccountSummary;
import com.banque.model.TransactionRecord;
import com.banque.service.BankService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import java.sql.SQLException;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

public class BankGrpcService extends BankServiceGrpc.BankServiceImplBase {

    private final BankService bankService;
    private final UserRepository users;
    private final SessionStore sessions;

    public BankGrpcService(BankService bankService, UserRepository users, SessionStore sessions) {
        this.bankService = bankService;
        this.users = users;
        this.sessions = sessions;
    }

    /**
     * Seul RPC accessible SANS jeton (voir AuthInterceptor). Vérifie identifiant + mot de passe en base,
     * puis crée une session. Le message d'échec est IDENTIQUE que l'identifiant existe ou non :
     * on ne laisse pas deviner quels identifiants sont valides.
     */
    @Override
    public void login(LoginRequest request, StreamObserver<LoginReply> observer) {
        try {
            Optional<User> user = users.authenticate(request.getUsername(), request.getPassword().toCharArray());
            if (user.isEmpty()) {
                observer.onError(Status.UNAUTHENTICATED
                        .withDescription("Identifiant ou mot de passe incorrect").asRuntimeException());
                return;
            }
            observer.onNext(LoginReply.newBuilder()
                    .setToken(sessions.create(user.get()))
                    .setUsername(user.get().username())
                    .setFullName(user.get().fullName())
                    .setExpiresInSeconds(sessions.ttlSeconds())
                    .build());
            observer.onCompleted();
        } catch (SQLException e) {
            e.printStackTrace(); // détail SQL gardé côté serveur : jamais renvoyé au client
            observer.onError(Status.INTERNAL.withDescription("Erreur interne").asRuntimeException());
        }
    }

    @Override
    public void getBalance(AccountRequest request, StreamObserver<BalanceReply> observer) {
        reply(observer, () -> balanceReply(
                request.getAccountId(),
                bankService.getBalance(currentUserId(), request.getAccountId())));
    }

    @Override
    public void deposit(AmountRequest request, StreamObserver<BalanceReply> observer) {
        reply(observer, () -> balanceReply(
                request.getAccountId(),
                bankService.deposit(currentUserId(), request.getAccountId(), request.getAmount())));
    }

    @Override
    public void withdraw(AmountRequest request, StreamObserver<BalanceReply> observer) {
        reply(observer, () -> balanceReply(
                request.getAccountId(),
                bankService.withdraw(currentUserId(), request.getAccountId(), request.getAmount())));
    }

    @Override
    public void transfer(TransferRequest request, StreamObserver<TransferReply> observer) {
        reply(observer, () -> {
            bankService.transfer(currentUserId(), request.getFromAccount(), request.getToAccount(), request.getAmount());
            return TransferReply.newBuilder()
                    .setSuccess(true)
                    .setMessage("Virement effectué")
                    .build();
        });
    }

    // Server streaming : un message par transaction
    @Override
    public void getHistory(AccountRequest request, StreamObserver<Transaction> observer) {
        try {
            for (TransactionRecord record : bankService.getHistory(currentUserId(), request.getAccountId())) {
                observer.onNext(Transaction.newBuilder()
                        .setType(record.type())
                        .setAmount(record.amount())
                        .setDate(record.date().toString())
                        .setBalanceAfter(record.balanceAfter())
                        .setTransferId(record.transferId() == null ? "" : record.transferId())
                        .setCounterpartyAccountId(record.counterpartyAccountId() == null
                                ? "" : record.counterpartyAccountId())
                        .build());
            }
            observer.onCompleted();
        } catch (RuntimeException e) {
            sendError(observer, e);
        }
    }

    @Override
    public void listAccounts(ListAccountsRequest request, StreamObserver<ListAccountsReply> observer) {
        reply(observer, () -> {
            ListAccountsReply.Builder builder = ListAccountsReply.newBuilder();
            for (AccountSummary a : bankService.listAccounts(currentUserId())) {
                builder.addAccounts(AccountInfo.newBuilder().setAccountId(a.id()).setBalance(a.balance()));
            }
            return builder.build();
        });
    }

    /**
     * Identité de l'appelant, posée par AuthInterceptor à partir du JETON. On ne la lit JAMAIS dans la requête :
     * un client pourrait y écrire n'importe quel identifiant. Passée à chaque opération du BankService.
     */
    private long currentUserId() {
        User user = AuthInterceptor.CURRENT_USER.get();
        if (user == null) throw new SecurityException("Appel non authentifié"); // ne devrait jamais arriver : échec fermé
        return user.id();
    }

    private BalanceReply balanceReply(String accountId, long balance) {
        return BalanceReply.newBuilder()
                .setAccountId(accountId)
                .setBalance(balance)
                .build();
    }

    // Envoie une seule réponse, ou l'erreur gRPC correspondante
    private <T> void reply(StreamObserver<T> observer, Supplier<T> action) {
        try {
            observer.onNext(action.get());
            observer.onCompleted();
        } catch (RuntimeException e) {
            sendError(observer, e);
        }
    }

    private void sendError(StreamObserver<?> observer, RuntimeException e) {
        Status status = switch (e) {
            case NoSuchElementException ex -> Status.NOT_FOUND;
            case IllegalArgumentException ex -> Status.INVALID_ARGUMENT;
            case IllegalStateException ex -> Status.FAILED_PRECONDITION;
            default -> Status.INTERNAL;
        };
        String message = e.getMessage();
        if (status.getCode() == Status.Code.INTERNAL) {
            e.printStackTrace();          // le détail reste dans les logs du serveur
            message = "Erreur interne";   // le client ne reçoit jamais de détail technique (SQL, chemins...)
        }
        observer.onError(status.withDescription(message).asRuntimeException());
    }
}