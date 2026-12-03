package com.banque.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sessions en MÉMOIRE : jeton -> utilisateur + date d'expiration.
 * Le jeton est "opaque" : 32 octets aléatoires sans aucun sens en eux-mêmes ; seul ce tableau
 * sait à qui il correspond. Conséquences : on peut l'annuler à tout moment (suppression de la ligne),
 * mais un redémarrage du serveur déconnecte tout le monde, et plusieurs serveurs ne pourraient pas
 * partager ces sessions (il faudrait alors une table en base ou des jetons signés type JWT).
 */
public class SessionStore {

    private static final Duration TTL = Duration.ofMinutes(30);

    private record Session(User user, Instant expiresAt) {}

    private final Map<String, Session> sessions = new ConcurrentHashMap<>(); // sûr entre threads gRPC
    private final SecureRandom random = new SecureRandom();

    public String create(User user) {
        Instant now = Instant.now();
        sessions.values().removeIf(s -> now.isAfter(s.expiresAt())); // nettoyage des sessions périmées
        byte[] bytes = new byte[32]; // 256 bits : impossible à deviner
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(token, new Session(user, now.plus(TTL)));
        return token;
    }

    public Optional<User> validate(String token) {
        if (token == null) return Optional.empty(); // ConcurrentHashMap.get(null) lèverait une exception
        Session s = sessions.get(token);
        if (s == null) return Optional.empty();
        if (Instant.now().isAfter(s.expiresAt())) {
            sessions.remove(token);
            return Optional.empty();
        }
        return Optional.of(s.user());
    }

    public long ttlSeconds() { return TTL.toSeconds(); }
}
