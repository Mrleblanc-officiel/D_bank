package com.banque;

import com.banque.grpc.BankGrpcService;
import com.banque.service.BankService;
import io.grpc.Server;
import io.grpc.ServerBuilder;

import java.io.IOException;

public class BankServer {

    private static final int PORT = 50051;

    public static void main(String[] args) throws IOException, InterruptedException {
        Server server = ServerBuilder.forPort(PORT)
                .addService(new BankGrpcService(new BankService()))
                .build()
                .start();

        System.out.println("Serveur gRPC démarré sur le port " + PORT);
        Runtime.getRuntime().addShutdownHook(new Thread(server::shutdown));
        server.awaitTermination();
    }
}