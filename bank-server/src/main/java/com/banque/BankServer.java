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
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

public class BankServer {

    public static final int DEFAULT_PORT = 50051;

    /** Lit le port d'écoute depuis {@code -Ddaobank.port}, sinon {@code BANK_PORT}, sinon {@code 50051}. */
    public static int resolvePort() {
        String raw = System.getProperty("daobank.port");
        if (raw == null || raw.isBlank()) {
            raw = System.getenv("BANK_PORT");
        }
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PORT;
        }
        int port = Integer.parseInt(raw.trim());
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port serveur invalide : " + port + " (attendu : 1..65535).");
        }
        return port;
    }

    public static void main(String[] args) throws IOException, InterruptedException, SQLException {
        int port = resolvePort();
        Database.init(); // crée la base H2 et les tables si besoin
        SessionStore sessions = new SessionStore();
        BankGrpcService service = new BankGrpcService(new BankService(), new UserRepository(), sessions);

        Server server = ServerBuilder.forPort(port)
                // intercept() place l'AuthInterceptor DEVANT le service : chaque appel y passe d'abord
                .addService(ServerInterceptors.intercept(service, new AuthInterceptor(sessions)))
                .build()
                .start();

        System.out.println("Serveur gRPC DAOBANK démarré sur le port " + port + " (toutes interfaces 0.0.0.0)");
        System.out.println("Base H2 : " + Database.describeResolvedLocation());
        List<String> localIps = detectActiveIpv4Addresses();
        if (!localIps.isEmpty()) {
            System.out.println("Adresses IPv4 locales détectées (à utiliser depuis un client distant) :");
            for (String ip : localIps) {
                System.out.println("  - " + ip + ":" + port);
            }
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            service.eventHub().closeAll();
            server.shutdown();
        }));
        server.awaitTermination();
    }

    private static List<String> detectActiveIpv4Addresses() {
        List<String> ips = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback() || iface.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && !addr.isLinkLocalAddress()) {
                        ips.add(addr.getHostAddress() + " (" + iface.getDisplayName() + ")");
                    }
                }
            }
        } catch (Exception ignored) {
            // Simple aide d'affichage ; ne bloque jamais le démarrage du serveur.
        }
        return ips;
    }
}