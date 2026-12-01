package com.banque.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class Account {

    private final String id;
    private double balance;
    private final List<TransactionRecord> history = new ArrayList<>();

    public Account(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public synchronized double getBalance() {
        return balance;
    }

    private static void checkAmount(double amount) {
        if (!Double.isFinite(amount) || amount <= 0) {
            throw new IllegalArgumentException("Le montant doit être positif");
        }
    }

    public synchronized void deposit(double amount) {
        checkAmount(amount);
        balance += amount;
        history.add(new TransactionRecord("DEPOT", amount, LocalDateTime.now(), balance));
    }

    public synchronized void withdraw(double amount) {
        checkAmount(amount);
        if (amount > balance) {
            throw new IllegalStateException("Solde insuffisant");
        }
        balance -= amount;
        history.add(new TransactionRecord("RETRAIT", amount, LocalDateTime.now(), balance));
    }

    public synchronized List<TransactionRecord> getHistory() {
        return new ArrayList<>(history);
    }
}