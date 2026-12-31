package com.jmqx.broker.ratelimit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight fixed-window rate limiter counting requests per second per key.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public class FixedWindowRateLimiter implements RateLimitStrategy {
    private final int limitPerSecond;
    private final long idleEvictMs;
    private final ConcurrentHashMap<String, Counter> counters = new ConcurrentHashMap<>();

    public FixedWindowRateLimiter(int limitPerSecond, long idleEvictMs) {
        this.limitPerSecond = Math.max(0, limitPerSecond);
        this.idleEvictMs = Math.max(1_000L, idleEvictMs);
    }

    /**
     * Attempts to acquire one permit.
     *
     * @return true if allowed, false if rate-limited
     */
    @Override
    public boolean tryAcquire(String key, long nowMs) {
        if (limitPerSecond <= 0) {
            return true;
        }
        if (key == null || key.isBlank()) {
            return true;
        }
        long second = nowMs / 1000L;
        Counter counter = counters.computeIfAbsent(key, ignored -> new Counter(second, 0, nowMs));
        synchronized (counter) {
            if (counter.windowSecond != second) {
                counter.windowSecond = second;
                counter.count = 0;
            }
            counter.lastAccessMs = nowMs;
            if (counter.count >= limitPerSecond) {
                return false;
            }
            counter.count++;
            return true;
        }
    }

    /**
     * Evicts idle keys to prevent unbounded map growth.
     */
    @Override
    public void cleanup(long nowMs) {
        for (Map.Entry<String, Counter> entry : counters.entrySet()) {
            Counter counter = entry.getValue();
            if (counter == null) {
                continue;
            }
            if (nowMs - counter.lastAccessMs <= idleEvictMs) {
                continue;
            }
            counters.remove(entry.getKey(), counter);
        }
    }

    private static final class Counter {
        private long windowSecond;
        private int count;
        private volatile long lastAccessMs;

        private Counter(long windowSecond, int count, long lastAccessMs) {
            this.windowSecond = windowSecond;
            this.count = count;
            this.lastAccessMs = lastAccessMs;
        }
    }
}
