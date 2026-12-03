package com.banque.model;

/** Un compte vu par son propriétaire : numéro + solde en centimes. */
public record AccountSummary(String id, long balance) {}
