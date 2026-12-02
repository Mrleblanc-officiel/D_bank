package com.banque.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class Account {

    private final String id;
    private long balance; // en centimes
    private final List<TransactionRecord> history = new ArrayList<>();

    public Account(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public synchronized long getBalance() {
        return balance;
    }

    private static void checkAmount(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Le montant doit être positif");
        }
    }

    public synchronized void deposit(long amount) {
        checkAmount(amount);
        try {
            balance = Math.addExact(balance, amount);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Montant trop élevé");
        }
        history.add(new TransactionRecord("DEPOT", amount, LocalDateTime.now(), balance));
    }

    public synchronized void withdraw(long amount) {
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