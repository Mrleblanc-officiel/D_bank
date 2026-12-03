package com.banque.db;

import com.banque.auth.UserRepository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Crée des données de DÉMONSTRATION (relançable sans danger : ce qui existe déjà est conservé).
 *   demo  possède ACC0001 (100 000,00) et ACC0003 (25 000,00)
 *   demo2 possède ACC0002 (50 000,00)
 * Usage : SeedDemoData <motdepasse-de-demo>   -- ARRÊTER le serveur avant : un fichier H2 ne s'ouvre
 * que dans UN processus à la fois. À ne jamais utiliser en production.
 */
public class SeedDemoData {

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.out.println("Usage : SeedDemoData <motdepasse-de-demo>");
            return;
        }
        Database.init();
        UserRepository users = new UserRepository();
        char[] password = args[0].toCharArray();

        long demo = ensureUser(users, "demo", "Utilisateur de démo", password);
        long demo2 = ensureUser(users, "demo2", "Deuxième utilisateur", password);

        ensureAccount("ACC0001", demo, 10_000_000);   // montants en centimes
        ensureAccount("ACC0002", demo2, 5_000_000);
        ensureAccount("ACC0003", demo, 2_500_000);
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
