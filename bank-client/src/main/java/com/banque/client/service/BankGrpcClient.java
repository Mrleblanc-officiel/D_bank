package com.banque.client.service;

import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;

import java.util.concurrent.TimeUnit;

/**
 * Seule classe du client qui connaît gRPC : les écrans (contrôleurs) passent par elle et ne voient
 * jamais de canal, de stub ni de jeton. Un seul exemplaire pour toute l'application.
 *
 * ATTENTION : ces méthodes BLOQUENT jusqu'à la réponse du serveur. Elles ne doivent JAMAIS être
 * appelées depuis le thread de l'interface (la fenêtre se figerait) : les contrôleurs les lancent
 * dans une tâche de fond (javafx.concurrent.Task).
 */
public class BankGrpcClient implements AutoCloseable {

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private final ManagedChannel channel; // la connexion réseau (HTTP/2), réutilisée pour tous les appels
    private volatile BankServiceGrpc.BankServiceBlockingStub authenticatedStub; // null tant qu'on n'est pas connecté
    private volatile String fullName;

    public BankGrpcClient(String host, int port) {
        // usePlaintext() = pas de TLS : le mot de passe circule en clair (acceptable en local, à corriger plus tard)
        this.channel = ManagedChannelBuilder.forAddress(host, port).usePlaintext().build();
    }

    /** Se connecte ; en cas d'échec lève StatusRuntimeException (UNAUTHENTICATED, UNAVAILABLE, ...). */
    public LoginReply login(String username, String password) {
        LoginReply reply = BankServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(10, TimeUnit.SECONDS) // sans délai maximum, un serveur muet bloquerait indéfiniment
                .login(LoginRequest.newBuilder().setUsername(username).setPassword(password).build());

        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Bearer " + reply.getToken());
        // Ce stub joint le jeton à CHAQUE appel suivant
        this.authenticatedStub = BankServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
        this.fullName = reply.getFullName();
        return reply;
    }

    /** Oublie le jeton côté client. (Le serveur n'a pas encore de Logout : le jeton y reste valide jusqu'à expiration.) */
    public void logout() {
        this.authenticatedStub = null;
        this.fullName = null;
    }

    public boolean isLoggedIn() { return authenticatedStub != null; }

    public String fullName() { return fullName; }

    /** Stub authentifié, pour les futures opérations (solde, dépôt...). */
    public BankServiceGrpc.BankServiceBlockingStub stub() {
        BankServiceGrpc.BankServiceBlockingStub s = authenticatedStub;
        if (s == null) throw new IllegalStateException("Non connecté");
        return s;
    }

    @Override
    public void close() {
        channel.shutdown();
        try {
            channel.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
