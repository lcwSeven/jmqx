package com.jmqx.broker.ratelimit;

/**
 * Rate-limiting strategy interface.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public interface RateLimitStrategy {
    /**
     * Attempts to acquire one access permit.
     *
     * @return true if allowed, false if rate-limited
     */
    boolean tryAcquire(String key, long nowMs);

    /**
     * Cleans up state for idle keys to reduce memory usage.
     */
    void cleanup(long nowMs);
}
