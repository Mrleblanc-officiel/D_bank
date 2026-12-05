package com.banque.db;

import com.banque.auth.UserRepository;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;

/**
 * Crée des données de DÉMONSTRATION (relançable sans danger : ce qui existe déjà est conservé).
 *   demo  possède ACC0001 (100 000,00) et ACC0003 (25 000,00)
 *   demo2 possède ACC0002 (50 000,00)
 * Usage recommandé (saisie masquée) : SeedDemoData
 * Repli (tests / automatisation)   : variable d'environnement DAOBANK_DEMO_PASSWORD ou 1 argument.
 * ARRÊTER le serveur avant : un fichier H2 ne s'ouvre que dans UN processus à la fois.
 * À ne jamais utiliser en production.
 */
public class SeedDemoData {

    public static final String ENV_DEMO_PASSWORD = "DAOBANK_DEMO_PASSWORD";

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && ("-h".equals(args[0]) || "--help".equals(args[0]))) {
            printUsage();
            return;
        }
        if (args.length > 1) {
            printUsage();
            System.exit(2);
            return;
        }

        char[] password = resolveDemoPassword(args);
        if (password == null || password.length == 0) {
            System.err.println("Aucun mot de passe saisi : initialisation annulée.");
            System.exit(2);
            return;
        }

        try {
            System.out.println("Base H2 cible : " + Database.describeResolvedLocation());
            Database.init();
            UserRepository users = new UserRepository();

            long demo = ensureUser(users, "demo", "Utilisateur de démo", password);
            long demo2 = ensureUser(users, "demo2", "Deuxième utilisateur", password);

            ensureAccount("ACC0001", demo, 10_000_000);   // montants en centimes
            ensureAccount("ACC0002", demo2, 5_000_000);
            ensureAccount("ACC0003", demo, 2_500_000);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static void printUsage() {
        System.out.println("Usage recommandé (saisie masquée) : SeedDemoData");
        System.out.println("Options :");
        System.out.println("  -h, --help   Affiche cette aide");
        System.out.println("Alternative : variable d'environnement " + ENV_DEMO_PASSWORD + " (ou 1 argument CLI).");
    }

    private static char[] resolveDemoPassword(String[] args) throws IOException {
        if (args.length == 1) {
            System.err.println("[AVERTISSEMENT] Préférez l'exécution sans argument (saisie masquée) afin de ne pas laisser le mot de passe dans l'historique du terminal.");
            return args[0].toCharArray();
        }
        String env = System.getenv(ENV_DEMO_PASSWORD);
        if (env != null && !env.isEmpty()) {
            return env.toCharArray();
        }
        Console console = System.console();
        if (console != null) {
            char[] first = console.readPassword("Mot de passe de démonstration à attribuer à demo / demo2 (saisie masquée) : ");
            if (first == null || first.length == 0) {
                return new char[0];
            }
            char[] confirm = console.readPassword("Confirmez le mot de passe : ");
            if (confirm == null || !Arrays.equals(first, confirm)) {
                Arrays.fill(first, '\0');
                if (confirm != null) Arrays.fill(confirm, '\0');
                throw new IllegalArgumentException("Les deux saisies ne correspondent pas.");
            }
            Arrays.fill(confirm, '\0');
            return first;
        }
        System.out.print("Console non interactive détectée. Mot de passe pour demo / demo2 : ");
        System.out.flush();
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = reader.readLine();
        return line == null ? new char[0] : line.toCharArray();
    }

    private static long ensureUser(UserRepository users, String username, String fullName, char[] password) throws SQLException {
        if (users.findByUsername(username).isEmpty()) {
            users.create(username, fullName, password);
            System.out.println("Utilisateur créé : " + username);
        }
        return users.findByUsername(username).orElseThrow().id();
    }

    private static void ensureAccount(String id, long ownerId, long initialCents) throws SQLException {
        try (Connection c = Database.connection()) {
            c.setAutoCommit(false);
            try (PreparedStatement check = c.prepareStatement("SELECT 1 FROM accounts WHERE id = ?")) {
                check.setString(1, id);
                if (check.executeQuery().next()) {
                    System.out.println("Compte déjà présent : " + id);
                    return;
                }
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO accounts (id, owner_id, balance) VALUES (?, ?, ?)")) {
                ps.setString(1, id); ps.setLong(2, ownerId); ps.setLong(3, initialCents);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO transactions (account_id, type, amount, balance_after) VALUES (?, 'DEPOT', ?, ?)")) {
                ps.setString(1, id); ps.setLong(2, initialCents); ps.setLong(3, initialCents);
                ps.executeUpdate();
            }
            c.commit();
            System.out.println("Compte créé : " + id);
        }
    }
}
