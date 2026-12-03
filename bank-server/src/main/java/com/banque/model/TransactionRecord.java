package com.banque.model;

import java.time.LocalDateTime;

public record TransactionRecord (
        String type,
        long amount,
        LocalDateTime date,
        long balanceAfter
) {}

