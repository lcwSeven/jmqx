/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jmqx.broker.ratelimit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token-bucket rate limiter (one bucket per key, capacity = rate per second).
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public class TokenBucketRateLimiter implements RateLimitStrategy {
    private final int ratePerSecond;
    private final int capacity;
    private final long idleEvictMs;
    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    public TokenBucketRateLimiter(int ratePerSecond, long idleEvictMs) {
        this.ratePerSecond = Math.max(0, ratePerSecond);
        this.capacity = Math.max(1, this.ratePerSecond);
        this.idleEvictMs = Math.max(1_000L, idleEvictMs);
    }

    @Override
    public boolean tryAcquire(String key, long nowMs) {
        if (ratePerSecond <= 0 || key == null || key.isBlank()) {
            return true;
        }
        TokenBucket bucket = buckets.computeIfAbsent(key, ignored -> new TokenBucket(capacity, nowMs));
        synchronized (bucket) {
            refill(bucket, nowMs);
            bucket.lastAccessMs = nowMs;
            if (bucket.tokens < 1.0D) {
                return false;
            }
            bucket.tokens -= 1.0D;
            return true;
        }
    }

    @Override
    public void cleanup(long nowMs) {
        for (Map.Entry<String, TokenBucket> entry : buckets.entrySet()) {
            TokenBucket bucket = entry.getValue();
            if (bucket == null) {
                continue;
            }
            if (nowMs - bucket.lastAccessMs <= idleEvictMs) {
                continue;
            }
            buckets.remove(entry.getKey(), bucket);
        }
    }

    private void refill(TokenBucket bucket, long nowMs) {
        long elapsedMs = nowMs - bucket.lastRefillMs;
        if (elapsedMs <= 0) {
            return;
        }
        double refillTokens = (elapsedMs * ratePerSecond) / 1000.0D;
        bucket.tokens = Math.min(capacity, bucket.tokens + refillTokens);
        bucket.lastRefillMs = nowMs;
    }

    private static final class TokenBucket {
        private double tokens;
        private long lastRefillMs;
        private volatile long lastAccessMs;

        private TokenBucket(int capacity, long nowMs) {
            this.tokens = capacity;
            this.lastRefillMs = nowMs;
            this.lastAccessMs = nowMs;
        }
    }
}
