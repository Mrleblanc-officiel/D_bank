package com.banque.auth;

/** Un utilisateur authentifié. Volontairement SANS le hash : il ne sort jamais de UserRepository. */
public record User(long id, String username, String fullName) {}
