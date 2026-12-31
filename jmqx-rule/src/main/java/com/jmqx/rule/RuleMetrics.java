package com.jmqx.rule;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Runtime metrics for a single rule.
 */
public final class RuleMetrics {
    private final AtomicLong evaluatedCount = new AtomicLong(0L);
    private final AtomicLong matchedCount = new AtomicLong(0L);
    private final AtomicLong failedCount = new AtomicLong(0L);

    public void recordEvaluated() {
        evaluatedCount.incrementAndGet();
    }

    public void recordMatched() {
        matchedCount.incrementAndGet();
    }

    public void recordFailed() {
        failedCount.incrementAndGet();
    }

    public Snapshot snapshot() {
        return new Snapshot(evaluatedCount.get(), matchedCount.get(), failedCount.get());
    }

    public record Snapshot(long evaluated, long matched, long failed) {
    }
}
