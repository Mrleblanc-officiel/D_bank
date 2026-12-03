package com.banque.auth;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Hachage des mots de passe avec PBKDF2-HMAC-SHA256 (fourni par le JDK : aucune dépendance).
 *
 * Un HASH n'est pas réversible : on ne retrouve pas le mot de passe, on RECALCULE le hash du mot
 * de passe saisi et on compare. Deux protections :
 *  - SEL (salt) : octets aléatoires propres à chaque utilisateur, ajoutés avant le calcul.
 *    Deux utilisateurs au même mot de passe ont des hashs différents ; les tables pré-calculées
 *    ("rainbow tables") deviennent inutiles.
 *  - ITÉRATIONS : on répète le calcul 600 000 fois pour le rendre LENT (~0,2 s) : négligeable pour
 *    un login, mais pénible pour un attaquant qui teste des millions de mots de passe.
 *
 * Format stocké : pbkdf2_sha256$<itérations>$<sel base64>$<hash base64>
 * (les itérations sont stockées avec le hash : on pourra les augmenter plus tard sans casser les anciens).
 */
public final class PasswordHasher {

    private static final String PREFIX = "pbkdf2_sha256";
    private static final int ITERATIONS = 600_000; // valeur recommandée par l'OWASP pour PBKDF2-SHA256 (à revérifier)
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom(); // aléa cryptographique (pas java.util.Random)

    private PasswordHasher() {}

    public static String hash(char[] password) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] hash = derive(password, salt, ITERATIONS);
        Base64.Encoder b64 = Base64.getEncoder();
        return PREFIX + "$" + ITERATIONS + "$" + b64.encodeToString(salt) + "$" + b64.encodeToString(hash);
    }

    public static boolean verify(char[] password, String stored) {
        try {
            String[] p = stored.split("\\$");
            if (p.length != 4 || !PREFIX.equals(p[0])) return false;
            byte[] expected = Base64.getDecoder().decode(p[3]);
            byte[] actual = derive(password, Base64.getDecoder().decode(p[2]), Integer.parseInt(p[1]));
            // isEqual : comparaison en temps CONSTANT (un == / equals s'arrête au 1er octet différent
            // et laisse deviner le hash par mesure du temps de réponse).
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException e) { // format corrompu (base64 ou entier invalide)
            return false;
        }
    }

    private static byte[] derive(char[] password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 indisponible", e);
        } finally {
            spec.clearPassword(); // efface la copie du mot de passe gardée par la spec
        }
    }
}
