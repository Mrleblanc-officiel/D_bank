package com.banque.grpc;

import com.banque.model.TransactionRecord;
import com.banque.service.BankService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import java.util.NoSuchElementException;
import java.util.function.Supplier;

public class BankGrpcService extends BankServiceGrpc.BankServiceImplBase {

    private final BankService bankService;

    public BankGrpcService(BankService bankService) {
        this.bankService = bankService;
    }

    @Override
    public void getBalance(AccountRequest request, StreamObserver<BalanceReply> observer) {
        reply(observer, () -> balanceReply(
                request.getAccountId(),
                bankService.getBalance(request.getAccountId())));
    }

    @Override
    public void deposit(AmountRequest request, StreamObserver<BalanceReply> observer) {
        reply(observer, () -> balanceReply(
                request.getAccountId(),
                bankService.deposit(request.getAccountId(), request.getAmount())));
    }

    @Override
    public void withdraw(AmountRequest request, StreamObserver<BalanceReply> observer) {
        reply(observer, () -> balanceReply(
                request.getAccountId(),
                bankService.withdraw(request.getAccountId(), request.getAmount())));
    }

    @Override
    public void transfer(TransferRequest request, StreamObserver<TransferReply> observer) {
        reply(observer, () -> {
            bankService.transfer(request.getFromAccount(), request.getToAccount(), request.getAmount());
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
            for (TransactionRecord record : bankService.getHistory(request.getAccountId())) {
                observer.onNext(Transaction.newBuilder()
                        .setType(record.type())
                        .setAmount(record.amount())
                        .setDate(record.date().toString())
                        .setBalanceAfter(record.balanceAfter())
                        .build());
            }
            observer.onCompleted();
        } catch (RuntimeException e) {
            sendError(observer, e);
        }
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
        observer.onError(status.withDescription(e.getMessage()).asRuntimeException());
    }
}