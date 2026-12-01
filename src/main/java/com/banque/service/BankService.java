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
        // Sample accounts for testing
        addAccount("ACC0001", 100_000);
        addAccount("ACC0002", 50_000);
        addAccount("ACC0003", 25_000);
    }

    private void addAccount(String id, double initialDeposit) {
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

    public double getBalance(String accountId) {
        return findAccount(accountId).getBalance();
    }

    public double deposit(String accountId, double amount) {
        Account account = findAccount(accountId);
        account.deposit(amount);
        return account.getBalance();
    }

    public double withdraw(String accountId, double amount) {
        Account account = findAccount(accountId);
        account.withdraw(amount);
        return account.getBalance();
    }

    public void transfer(String fromId, String toId, double amount) {
        if (fromId.equals(toId)) {
            throw new IllegalArgumentException("Les deux comptes doivent être différents");
        }
        Account from = findAccount(fromId);
        Account to = findAccount(toId);

        // Always lock in the same order (by id) to avoid deadlocks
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