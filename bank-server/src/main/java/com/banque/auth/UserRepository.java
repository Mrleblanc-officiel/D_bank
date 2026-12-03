package com.banque.auth;

import com.banque.db.Database;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Accès aux utilisateurs en base. Toutes les requêtes sont des PreparedStatement : les valeurs sont
 * passées via "?" et jamais concaténées dans le SQL -> protège de l'INJECTION SQL.
 */
public class UserRepository {

    // Hash "bidon" calculé une fois : sert à dépenser le même temps quand l'utilisateur n'existe pas.
    private static final String DUMMY_HASH = PasswordHasher.hash("mot-de-passe-bidon".toCharArray());

    public void create(String username, String fullName, char[] password) throws SQLException {
        String sql = "INSERT INTO users (username, full_name, password_hash) VALUES (?, ?, ?)";
        try (Connection c = Database.connection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, normalize(username));
            ps.setString(2, fullName);
            ps.setString(3, PasswordHasher.hash(password));
            ps.executeUpdate();
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) { // 23505 = violation de contrainte UNIQUE (norme SQL)
                throw new IllegalArgumentException("Identifiant déjà utilisé");
            }
            throw e;
        }
    }

    /** Renvoie l'utilisateur si identifiant + mot de passe sont corrects, sinon Optional.empty(). */
    public Optional<User> authenticate(String username, char[] password) throws SQLException {
        String sql = "SELECT id, username, full_name, password_hash FROM users WHERE username = ?";
        try (Connection c = Database.connection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, normalize(username));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    PasswordHasher.verify(password, DUMMY_HASH); // même durée : on ne révèle pas si l'identifiant existe
                    return Optional.empty();
                }
                if (PasswordHasher.verify(password, rs.getString("password_hash"))) {
                    return Optional.of(new User(rs.getLong("id"), rs.getString("username"), rs.getString("full_name")));
                }
                return Optional.empty();
            }
        }
    }

    public Optional<User> findByUsername(String username) throws SQLException {
        String sql = "SELECT id, username, full_name FROM users WHERE username = ?";
        try (Connection c = Database.connection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, normalize(username));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? Optional.of(new User(rs.getLong("id"), rs.getString("username"), rs.getString("full_name")))
                        : Optional.empty();
            }
        }
    }

    private static String normalize(String username) {
        return username.trim().toLowerCase();
    }
}
