package com.banque.service;

import com.banque.db.Database;
import com.banque.model.AccountSummary;
import com.banque.model.TransactionRecord;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Logique bancaire, maintenant adossée à la base H2.
 *
 * AUTORISATION : chaque méthode reçoit le userId de l'appelant (tiré du jeton) et ne touche qu'aux
 * comptes dont il est propriétaire. Un compte qui existe mais appartient à quelqu'un d'autre est
 * traité EXACTEMENT comme un compte inexistant (NOT_FOUND) : on ne révèle pas quels numéros existent.
 *
 * TRANSACTION SQL : chaque opération est "tout ou rien" (commit ou rollback). Les lignes de comptes
 * concernées sont verrouillées (SELECT ... FOR UPDATE) : deux retraits simultanés ne peuvent pas
 * lire le même solde et le dépasser.
 * Les exceptions métier gardent les mêmes types qu'avant (NoSuchElement, IllegalArgument, IllegalState),
 * donc la conversion en codes gRPC dans BankGrpcService ne change pas.
 */
public class BankService {

    /** Panne technique de la base : devient INTERNAL côté gRPC, sans détail pour le client. */
    public static class DataAccessException extends RuntimeException {
        public DataAccessException(Throwable cause) { super(cause); }
    }

    @FunctionalInterface
    private interface Work<T> { T run(Connection c) throws SQLException; }

    public long getBalance(long userId, String accountId) {
        return inTransaction(c -> ownedBalance(c, userId, accountId, false));
    }

    public long deposit(long userId, String accountId, long amount) {
        checkAmount(amount);
        return inTransaction(c -> {
            long balance = ownedBalance(c, userId, accountId, true);
            long newBalance = add(balance, amount);
            setBalance(c, accountId, newBalance);
            record(c, accountId, "DEPOT", amount, newBalance);
            return newBalance;
        });
    }

    public long withdraw(long userId, String accountId, long amount) {
        checkAmount(amount);
        return inTransaction(c -> {
            long balance = ownedBalance(c, userId, accountId, true);
            if (amount > balance) throw new IllegalStateException("Solde insuffisant");
            long newBalance = balance - amount;
            setBalance(c, accountId, newBalance);
            record(c, accountId, "RETRAIT", amount, newBalance);
            return newBalance;
        });
    }

    /** Résultat interne d'un virement validé (après commit), permettant de notifier le propriétaire destinataire. */
    public record TransferOutcome(long recipientUserId, String fromAccountId, String toAccountId) {}

    /** Le compte SOURCE doit appartenir à l'appelant ; le compte destination doit seulement exister. */
    public TransferOutcome transfer(long userId, String fromId, String toId, long amount) {
        if (fromId.equals(toId)) throw new IllegalArgumentException("Les deux comptes doivent être différents");
        checkAmount(amount);
        return inTransaction(c -> {
            // Verrouille les DEUX lignes, toujours dans l'ordre des ids (ORDER BY) : évite l'interblocage
            // quand deux virements croisés (A->B et B->A) arrivent en même temps.
            Map<String, long[]> rows = new HashMap<>(); // id -> {propriétaire, solde}
            String sql = "SELECT id, owner_id, balance FROM accounts WHERE id IN (?, ?) ORDER BY id FOR UPDATE";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, fromId);
                ps.setString(2, toId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) rows.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3)});
                }
            }
            long[] from = rows.get(fromId);
            long[] to = rows.get(toId);
            if (from == null || from[0] != userId) throw new NoSuchElementException("Compte introuvable : " + fromId);
            if (to == null) throw new NoSuchElementException("Compte introuvable : " + toId);
            if (amount > from[1]) throw new IllegalStateException("Solde insuffisant");

            long newFrom = from[1] - amount;
            long newTo = add(to[1], amount);
            setBalance(c, fromId, newFrom);
            setBalance(c, toId, newTo);
            // Une seule opération métier produit deux écritures comptables liées.
            // Le même identifiant permet de reconnaître le virement dans les deux historiques.
            String transferId = UUID.randomUUID().toString();
            record(c, fromId, "VIREMENT_SORTANT", amount, newFrom, transferId, toId);
            record(c, toId, "VIREMENT_ENTRANT", amount, newTo, transferId, fromId);
            return new TransferOutcome(to[0], fromId, toId);
        });
    }

    public List<TransactionRecord> getHistory(long userId, String accountId) {
        return inTransaction(c -> {
            ownedBalance(c, userId, accountId, false); // vérifie la propriété (sinon NoSuchElementException)
            List<TransactionRecord> list = new ArrayList<>();
            String sql = "SELECT type, amount, created_at, balance_after, transfer_id, counterparty_account_id " +
                    "FROM transactions WHERE account_id = ? ORDER BY id";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, accountId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        list.add(new TransactionRecord(rs.getString(1), rs.getLong(2),
                                rs.getTimestamp(3).toLocalDateTime(), rs.getLong(4),
                                rs.getString(5), rs.getString(6)));
                    }
                }
            }
            return list;
        });
    }

    /** Les comptes de l'appelant UNIQUEMENT : le filtre owner_id est dans la requête. */
    public List<AccountSummary> listAccounts(long userId) {
        return inTransaction(c -> {
            List<AccountSummary> list = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT id, balance FROM accounts WHERE owner_id = ? ORDER BY id")) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) list.add(new AccountSummary(rs.getString(1), rs.getLong(2)));
                }
            }
            return list;
        });
    }

    // ---------- outils internes ----------

    /** Solde du compte SI il appartient à userId ; sinon "introuvable". lock=true : verrouille la ligne. */
    private long ownedBalance(Connection c, long userId, String accountId, boolean lock) throws SQLException {
        String sql = "SELECT balance FROM accounts WHERE id = ? AND owner_id = ?" + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, accountId);
            ps.setLong(2, userId); // la propriété est vérifiée DANS la requête, pas après coup
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new NoSuchElementException("Compte introuvable : " + accountId);
                return rs.getLong(1);
            }
        }
    }

    private void setBalance(Connection c, String accountId, long balance) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE accounts SET balance = ? WHERE id = ?")) {
            ps.setLong(1, balance);
            ps.setString(2, accountId);
            ps.executeUpdate();
        }
    }

    private void record(Connection c, String accountId, String type, long amount, long balanceAfter) throws SQLException {
        record(c, accountId, type, amount, balanceAfter, null, null);
    }

    /** Enregistre une écriture et, si elle appartient à un virement, son lien vers le compte opposé. */
    private void record(Connection c, String accountId, String type, long amount, long balanceAfter,
                        String transferId, String counterpartyAccountId) throws SQLException {
        String sql = "INSERT INTO transactions " +
                "(account_id, type, amount, balance_after, transfer_id, counterparty_account_id) " +
                "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, accountId);
            ps.setString(2, type);
            ps.setLong(3, amount);
            ps.setLong(4, balanceAfter);
            ps.setString(5, transferId);
            ps.setString(6, counterpartyAccountId);
            ps.executeUpdate();
        }
    }

    private static long add(long balance, long amount) {
        try {
            return Math.addExact(balance, amount); // lève une exception au lieu de déborder silencieusement
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Montant trop élevé");
        }
    }

    private static void checkAmount(long amount) {
        if (amount <= 0) throw new IllegalArgumentException("Le montant doit être positif");
    }

    /** Ouvre une connexion, exécute le travail, puis COMMIT ; au moindre problème : ROLLBACK (rien n'est écrit). */
    private <T> T inTransaction(Work<T> work) {
        try (Connection c = Database.connection()) {
            c.setAutoCommit(false); // sinon chaque requête serait validée seule
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new DataAccessException(e);
        }
    }
}
