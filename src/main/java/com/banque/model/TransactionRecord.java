package com.banque.model;

import java.time.LocalDateTime;

public record TransactionRecord (
        String type,
        double amount,
        LocalDateTime date,
        double balanceAfter
) {}

