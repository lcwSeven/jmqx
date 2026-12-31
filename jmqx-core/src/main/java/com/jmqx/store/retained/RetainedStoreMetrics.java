package com.jmqx.store.retained;

/**
 * Snapshot of retained store runtime metrics.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public record RetainedStoreMetrics(int entries,
                                   long bytes,
                                   long evictedCount,
                                   long rejectedTooLargeCount,
                                   long rejectedCapacityCount,
                                   long updateCount) {
    public static final RetainedStoreMetrics EMPTY = new RetainedStoreMetrics(0, 0, 0, 0, 0, 0);

}
