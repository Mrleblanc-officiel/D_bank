package com.banque.benchmark.core.model;

import java.time.OffsetDateTime;

/**
 * Résultat mesuré (ou relu depuis un fichier CSV) d'une série individuelle d'appels séquentiels.
 *
 * <p>Remarque méthodologique : {@code serialCallsPerSecond} correspond à la cadence séquentielle observée
 * d'un client unique ({@code calls / (totalMs / 1000)}) ; ce n'est pas le débit maximal concurrent du serveur.
 */
public record SeriesResult(
        int runIndex,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        int calls,
        double totalMs,
        double meanMs,
        double medianMs,
        double p95Ms,
        double minMs,
        double maxMs,
        double stdDevMs,
        double cvPercent,
        double serialCallsPerSecond,
        long clientGcCountDelta,
        long clientGcTimeMsDelta,
        long clientJitTimeMsDelta
) {}
