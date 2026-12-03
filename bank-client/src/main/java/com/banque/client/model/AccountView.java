package com.banque.client.model;

/** Un compte tel qu'affiché dans la liste de gauche. Montant en CENTIMES (entier, jamais de double). */
public record AccountView(String id, long balance) {}
