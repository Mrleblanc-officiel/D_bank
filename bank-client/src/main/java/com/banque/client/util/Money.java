package com.banque.client.util;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;

/**
 * Conversion CENTIMES -> texte. Règle d'or : on ne passe JAMAIS par un double pour de l'argent.
 * BigDecimal.valueOf(10000, 2) = 100.00 exactement (10000 centimes, 2 décimales).
 * Si on veut changer la devise ou l'affichage des décimales, c'est ICI et nulle part ailleurs.
 */
public final class Money {

    private Money() {}

    /**
     * Saisie utilisateur -> CENTIMES : "1 500,50" ou "1500.5" donne 150050.
     * Lève IllegalArgumentException avec un message lisible si la saisie est vide, non numérique,
     * <= 0, a plus de 2 décimales ou dépasse la capacité d'un long. Jamais de double : BigDecimal.
     * (Confort côté client : le serveur revérifie tout, il ne fait jamais confiance à l'écran.)
     */
    public static long parse(String input) {
        if (input == null) throw new IllegalArgumentException("Saisissez un montant.");
        // retire espaces normaux et insécables (ceux que format() produit), accepte la virgule
        String clean = input.replaceAll("[\\s\\u00A0\\u202F]", "").replace(',', '.');
        if (clean.isEmpty()) throw new IllegalArgumentException("Saisissez un montant.");

        BigDecimal value;
        try {
            value = new BigDecimal(clean);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Montant invalide : utilisez des chiffres (ex. 1500,50).");
        }
        if (value.signum() <= 0) throw new IllegalArgumentException("Le montant doit être supérieur à zéro.");
        if (value.stripTrailingZeros().scale() > 2) throw new IllegalArgumentException("Deux décimales maximum.");
        try {
            return value.movePointRight(2).longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Montant trop élevé.");
        }
    }

    public static String format(long cents) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols();
        symbols.setGroupingSeparator('\u00A0'); // espace insécable : "100 000" ne se coupe pas en fin de ligne
        symbols.setDecimalSeparator(',');
        return new DecimalFormat("#,##0.00", symbols).format(BigDecimal.valueOf(cents, 2)) + " FCFA";
    }
}
