package com.banque;

import com.banque.auth.SessionStore;
import com.banque.auth.UserRepository;
import com.banque.db.Database;
import com.banque.grpc.AuthInterceptor;
import com.banque.grpc.BankGrpcService;
import com.banque.service.BankService;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerInterceptors;

import java.io.IOException;
import java.sql.SQLException;

public class BankServer {

    private static final int PORT = 50051;

    public static void main(String[] args) throws IOException, InterruptedException, SQLException {
        Database.init(); // crée la base H2 et la table users si besoin
        SessionStore sessions = new SessionStore();
        BankGrpcService service = new BankGrpcService(new BankService(), new UserRepository(), sessions);

        Server server = ServerBuilder.forPort(PORT)
                // intercept() place l'AuthInterceptor DEVANT le service : chaque appel y passe d'abord
                .addService(ServerInterceptors.intercept(service, new AuthInterceptor(sessions)))
                .build()
                .start();

        System.out.println("Serveur gRPC démarré sur le port " + PORT);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            service.eventHub().closeAll();
            server.shutdown();
        }));
        server.awaitTermination();
    }
}