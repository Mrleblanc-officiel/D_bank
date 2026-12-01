package com.banque;

import com.banque.grpc.AccountRequest;
import com.banque.grpc.AmountRequest;
import com.banque.grpc.BalanceReply;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.Transaction;
import com.banque.grpc.TransferReply;
import com.banque.grpc.TransferRequest;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.StatusRuntimeException;

import java.util.Iterator;
import java.util.concurrent.TimeUnit;

public class BankClientTest {

    private static final int PORT = 50051;
    private static final int CALLS = 1000;

    public static void main(String[] args) throws InterruptedException {
        // Pour tester sur deux machines : passer l'adresse IP du serveur en argument
        String host = args.length > 0 ? args[0] : "localhost";

        ManagedChannel channel = ManagedChannelBuilder.forAddress(host, PORT)
                .usePlaintext()
                .build();
        BankServiceGrpc.BankServiceBlockingStub stub = BankServiceGrpc.newBlockingStub(channel);

        try {
            System.out.println("=== Test des 5 opérations (serveur : " + host + ":" + PORT + ") ===\n");

            // 1. Consulter un solde
            BalanceReply balance = stub.getBalance(account("ACC0001"));
            System.out.println("1. GetBalance ACC0001 -> " + balance.getBalance());

            // 2. Déposer
            BalanceReply deposit = stub.deposit(amount("ACC0001", 5_000));
            System.out.println("2. Deposit 5000 sur ACC0001 -> nouveau solde " + deposit.getBalance());

            // 3. Retirer
            BalanceReply withdraw = stub.withdraw(amount("ACC0001", 2_000));
            System.out.println("3. Withdraw 2000 sur ACC0001 -> nouveau solde " + withdraw.getBalance());

            // 4. Virer entre comptes
            TransferReply transfer = stub.transfer(TransferRequest.newBuilder()
                    .setFromAccount("ACC0001")
                    .setToAccount("ACC0002")
                    .setAmount(10_000)
                    .build());
            System.out.println("4. Transfer 10000 ACC0001 -> ACC0002 : " + transfer.getMessage());

            // 5. Historique en streaming
            System.out.println("5. GetHistory ACC0001 (streaming) :");
            Iterator<Transaction> history = stub.getHistory(account("ACC0001"));
            while (history.hasNext()) {
                Transaction t = history.next();
                System.out.println("   " + t.getDate() + " | " + t.getType()
                        + " | " + t.getAmount() + " | solde après : " + t.getBalanceAfter());
            }

            // Cas d'erreur
            System.out.println("\n=== Cas d'erreur ===");
            tryCall("Compte inexistant", () -> stub.getBalance(account("XXX")));
            tryCall("Solde insuffisant", () -> stub.withdraw(amount("ACC0003", 99_999_999)));
            tryCall("Montant négatif", () -> stub.deposit(amount("ACC0003", -5)));
            tryCall("Montant NaN", () -> stub.deposit(amount("ACC0003", Double.NaN)));

            // Mesure : temps moyen de 1000 appels
            System.out.println("\n=== Mesure : " + CALLS + " appels GetBalance ===");
            for (int i = 0; i < 100; i++) {          // échauffement, non mesuré
                stub.getBalance(account("ACC0001"));
            }
            long start = System.nanoTime();
            for (int i = 0; i < CALLS; i++) {
                stub.getBalance(account("ACC0001"));
            }
            long elapsed = System.nanoTime() - start;
            System.out.printf("Total : %.2f ms | Moyenne par appel : %.4f ms%n",
                    elapsed / 1_000_000.0, elapsed / 1_000_000.0 / CALLS);

        } finally {
            channel.shutdown().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static AccountRequest account(String id) {
        return AccountRequest.newBuilder().setAccountId(id).build();
    }

    private static AmountRequest amount(String id, double amount) {
        return AmountRequest.newBuilder().setAccountId(id).setAmount(amount).build();
    }

    private static void tryCall(String label, Runnable call) {
        try {
            call.run();
            System.out.println(label + " -> PAS D'ERREUR (anormal)");
        } catch (StatusRuntimeException e) {
            System.out.println(label + " -> " + e.getStatus().getCode()
                    + " : " + e.getStatus().getDescription());
        }
    }
}