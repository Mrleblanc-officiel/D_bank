package com.banque.service;

import com.banque.model.Account;
import com.banque.model.TransactionRecord;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;

public class BankService {

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();

    public BankService() {
        // Comptes de test (montants en centimes)
        addAccount("ACC0001", 10_000_000); // 100 000,00
        addAccount("ACC0002", 5_000_000);  //  50 000,00
        addAccount("ACC0003", 2_500_000);  //  25 000,00
    }

    private void addAccount(String id, long initialDeposit) {
        Account account = new Account(id);
        account.deposit(initialDeposit);
        accounts.put(id, account);
    }

    private Account findAccount(String id) {
        Account account = accounts.get(id);
        if (account == null) {
            throw new NoSuchElementException("Compte introuvable : " + id);
        }
        return account;
    }

    public long getBalance(String accountId) {
        return findAccount(accountId).getBalance();
    }

    public long deposit(String accountId, long amount) {
        Account account = findAccount(accountId);
        account.deposit(amount);
        return account.getBalance();
    }

    public long withdraw(String accountId, long amount) {
        Account account = findAccount(accountId);
        account.withdraw(amount);
        return account.getBalance();
    }

    public void transfer(String fromId, String toId, long amount) {
        if (fromId.equals(toId)) {
            throw new IllegalArgumentException("Les deux comptes doivent être différents");
        }
        Account from = findAccount(fromId);
        Account to = findAccount(toId);

        // Toujours verrouiller dans le même ordre (par id) pour éviter les deadlocks
        Account first = fromId.compareTo(toId) < 0 ? from : to;
        Account second = first == from ? to : from;

        synchronized (first) {
            synchronized (second) {
                from.withdraw(amount);
                to.deposit(amount);
            }
        }
    }

    public List<TransactionRecord> getHistory(String accountId) {
        return findAccount(accountId).getHistory();
    }
}