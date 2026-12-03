package com.banque;

import com.banque.grpc.AccountRequest;
import com.banque.grpc.AmountRequest;
import com.banque.grpc.BalanceReply;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.AccountInfo;
import com.banque.grpc.ListAccountsReply;
import com.banque.grpc.ListAccountsRequest;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import com.banque.grpc.Transaction;
import com.banque.grpc.TransferReply;
import com.banque.grpc.TransferRequest;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;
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
        if (args.length < 3) {
            System.out.println("Usage : BankClientTest <hôte> <identifiant> <motdepasse>");
            channel.shutdownNow();
            return;
        }
        // Connexion : on obtient un jeton, puis TOUS les appels suivants le portent dans leurs en-têtes
        BankServiceGrpc.BankServiceBlockingStub stub = login(channel, args[1], args[2]);
        if (stub == null) { channel.shutdownNow(); return; }

        try {
            System.out.println("=== Test des 5 opérations (serveur : " + host + ":" + PORT + ") ===\n");

            // 1. Consulter un solde
            BalanceReply balance = stub.getBalance(account("ACC0001"));
            System.out.println("1. GetBalance ACC0001 -> " + fmt(balance.getBalance()));

            // 2. Déposer 5 000,00
            BalanceReply deposit = stub.deposit(amount("ACC0001", 500_000));
            System.out.println("2. Deposit 5000,00 sur ACC0001 -> nouveau solde " + fmt(deposit.getBalance()));

            // 3. Retirer 2 000,00
            BalanceReply withdraw = stub.withdraw(amount("ACC0001", 200_000));
            System.out.println("3. Withdraw 2000,00 sur ACC0001 -> nouveau solde " + fmt(withdraw.getBalance()));

            // 4. Virer 10 000,00
            TransferReply transfer = stub.transfer(TransferRequest.newBuilder()
                    .setFromAccount("ACC0001")
                    .setToAccount("ACC0002")
                    .setAmount(1_000_000)
                    .build());
            System.out.println("4. Transfer 10000,00 ACC0001 -> ACC0002 : " + transfer.getMessage());

            // 5. Historique en streaming
            ListAccountsReply accounts = stub.listAccounts(ListAccountsRequest.getDefaultInstance());
            System.out.println("4b. ListAccounts -> " + accounts.getAccountsCount() + " compte(s) :");
            for (AccountInfo a : accounts.getAccountsList()) System.out.println("    " + a.getAccountId() + " : " + fmt(a.getBalance()));

            System.out.println("5. GetHistory ACC0001 (streaming) :");
            Iterator<Transaction> history = stub.getHistory(account("ACC0001"));
            while (history.hasNext()) {
                Transaction t = history.next();
                System.out.println("   " + t.getDate() + " | " + t.getType()
                        + " | " + fmt(t.getAmount()) + " | solde après : " + fmt(t.getBalanceAfter()));
            }

            // Cas d'erreur
            System.out.println("\n=== Cas d'erreur ===");
            tryCall("Compte d'un autre utilisateur", () -> stub.getBalance(account("ACC0002")));
            tryCall("Sans jeton", () -> BankServiceGrpc.newBlockingStub(channel).getBalance(account("ACC0001")));
            tryCall("Mauvais mot de passe", () -> BankServiceGrpc.newBlockingStub(channel)
                    .login(LoginRequest.newBuilder().setUsername(args[1]).setPassword("faux").build()));
            tryCall("Compte inexistant", () -> stub.getBalance(account("XXX")));
            tryCall("Solde insuffisant", () -> stub.withdraw(amount("ACC0003", 999_999_999)));
            tryCall("Montant négatif", () -> stub.deposit(amount("ACC0003", -5)));
            tryCall("Montant zéro", () -> stub.deposit(amount("ACC0003", 0)));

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

    // Centimes -> texte lisible (affichage uniquement)
    private static String fmt(long cents) {
        return String.format("%,.2f", cents / 100.0);
    }

    /** Appelle Login puis renvoie un stub qui joint le jeton à chaque appel ; null si la connexion échoue. */
    private static BankServiceGrpc.BankServiceBlockingStub login(ManagedChannel channel, String user, String password) {
        try {
            LoginReply session = BankServiceGrpc.newBlockingStub(channel)
                    .login(LoginRequest.newBuilder().setUsername(user).setPassword(password).build());
            Metadata headers = new Metadata();
            headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + session.getToken());
            System.out.println("Connecté en tant que " + session.getFullName() + "\n");
            return BankServiceGrpc.newBlockingStub(channel)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
        } catch (StatusRuntimeException e) {
            System.out.println("Connexion refusée : " + e.getStatus());
            return null;
        }
    }

    private static AccountRequest account(String id) {
        return AccountRequest.newBuilder().setAccountId(id).build();
    }

    private static AmountRequest amount(String id, long cents) {
        return AmountRequest.newBuilder().setAccountId(id).setAmount(cents).build();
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