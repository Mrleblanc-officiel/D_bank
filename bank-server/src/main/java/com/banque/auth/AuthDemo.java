package com.banque.auth;

import com.banque.db.Database;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * TEST MANUEL de l'étape 4a (à lancer à la main, pas encore un vrai test automatisé).
 * Usage : AuthDemo <identifiant> <motdepasse>   -- le mot de passe saisi en argument reste dans
 * l'historique du terminal : n'utilise ICI qu'un mot de passe de démonstration.
 */
public class AuthDemo {

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.out.println("Usage : AuthDemo <identifiant> <motdepasse-de-demo>");
            return;
        }
        Database.init();
        UserRepository repo = new UserRepository();
        char[] pw = args[1].toCharArray();

        try {
            repo.create(args[0], "Utilisateur de démo", pw);
            System.out.println("Utilisateur créé.");
        } catch (IllegalArgumentException e) {
            System.out.println("Déjà existant (" + e.getMessage() + ") : on teste quand même.");
        }

        System.out.println("Bon mot de passe     -> " + repo.authenticate(args[0], pw).isPresent());
        System.out.println("Mauvais mot de passe -> " + repo.authenticate(args[0], "faux".toCharArray()).isPresent());
        System.out.println("Identifiant inconnu  -> " + repo.authenticate("inconnu", pw).isPresent());

        // Ce que la base contient réellement : un hash, jamais le mot de passe.
        try (Connection c = Database.connection();
             PreparedStatement ps = c.prepareStatement("SELECT username, password_hash FROM users")) {
            ResultSet rs = ps.executeQuery();
            System.out.println("\nContenu de la table users :");
            while (rs.next()) System.out.println("  " + rs.getString(1) + " -> " + rs.getString(2));
        }
    }
}
