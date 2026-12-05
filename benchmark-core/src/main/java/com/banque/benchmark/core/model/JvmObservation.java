package com.banque.benchmark.core.model;

import java.lang.management.CompilationMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;

/**
 * Instantané des compteurs internes de la JVM cliente (collecte mémoire GC et compilateur JIT).
 */
public record JvmObservation(long gcCount, long gcTimeMs, long jitCompilationTimeMs) {

    public static JvmObservation capture() {
        long gcCount = 0L;
        long gcTime = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = bean.getCollectionCount();
            long t = bean.getCollectionTime();
            if (c > 0) gcCount += c;
            if (t > 0) gcTime += t;
        }
        CompilationMXBean comp = ManagementFactory.getCompilationMXBean();
        long jitTime = (comp != null && comp.isCompilationTimeMonitoringSupported())
                ? comp.getTotalCompilationTime()
                : -1L;
        return new JvmObservation(gcCount, gcTime, jitTime);
    }

    public long gcCountDeltaSince(JvmObservation before) {
        return Math.max(0L, this.gcCount - before.gcCount);
    }

    public long gcTimeDeltaMsSince(JvmObservation before) {
        return Math.max(0L, this.gcTimeMs - before.gcTimeMs);
    }

    public long jitTimeDeltaMsSince(JvmObservation before) {
        if (before.jitCompilationTimeMs < 0 || this.jitCompilationTimeMs < 0) {
            return -1L;
        }
        return Math.max(0L, this.jitCompilationTimeMs - before.jitCompilationTimeMs);
    }
}
