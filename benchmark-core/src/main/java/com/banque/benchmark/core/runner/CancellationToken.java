package com.banque.benchmark.core.runner;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Jeton d'annulation coopératif multi-thread permettant d'interrompre proprement une campagne
 * (depuis un bouton « Arrêter » de Benchmark Studio ou un test) tout en conservant les séries déjà validées.
 */
public final class CancellationToken {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public void cancel() {
        cancelled.set(true);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }
}
