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

    public static String format(long cents) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols();
        symbols.setGroupingSeparator('\u00A0'); // espace insécable : "100 000" ne se coupe pas en fin de ligne
        symbols.setDecimalSeparator(',');
        return new DecimalFormat("#,##0.00", symbols).format(BigDecimal.valueOf(cents, 2)) + " FCFA";
    }
}
