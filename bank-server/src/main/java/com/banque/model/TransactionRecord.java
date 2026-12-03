package com.banque.model;

import java.time.LocalDateTime;

/** Une écriture de compte. Les champs de virement sont nuls pour dépôt/retrait classiques. */
public record TransactionRecord (
        String type,
        long amount,
        LocalDateTime date,
        long balanceAfter,
        String transferId,
        String counterpartyAccountId
) {}
