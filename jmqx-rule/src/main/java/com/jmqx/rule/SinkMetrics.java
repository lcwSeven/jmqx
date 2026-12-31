package com.jmqx.rule;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Throughput, drop, and dead-letter metrics for a single rule sink.
 */
public final class SinkMetrics {
    private final AtomicLong enqueuedCount = new AtomicLong(0L);
    private final AtomicLong deliveredCount = new AtomicLong(0L);
    private final AtomicLong droppedCount = new AtomicLong(0L);
    private final AtomicLong deadLetterCount = new AtomicLong(0L);
    private final AtomicLong retryCount = new AtomicLong(0L);

    public void recordEnqueued() {
        enqueuedCount.incrementAndGet();
    }

    public void recordDelivered(int count) {
        deliveredCount.addAndGet(count);
    }

    public void recordDropped() {
        droppedCount.incrementAndGet();
    }

    public void recordDeadLetter(int count) {
        deadLetterCount.addAndGet(count);
    }

    public void recordRetry() {
        retryCount.incrementAndGet();
    }

    public Snapshot snapshot() {
        return new Snapshot(
            enqueuedCount.get(),
            deliveredCount.get(),
            droppedCount.get(),
            deadLetterCount.get(),
            retryCount.get()
        );
    }

    public record Snapshot(long enqueued, long delivered, long dropped, long deadLetter, long retried) {
    }
}
