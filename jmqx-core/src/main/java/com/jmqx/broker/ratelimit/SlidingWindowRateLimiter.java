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

import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sliding-window rate limiter counting requests over the last 1 second per key.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public class SlidingWindowRateLimiter implements RateLimitStrategy {
    private static final long WINDOW_MS = 1000L;

    private final int limitPerSecond;
    private final long idleEvictMs;
    private final ConcurrentHashMap<String, SlidingWindowCounter> counters = new ConcurrentHashMap<>();

    public SlidingWindowRateLimiter(int limitPerSecond, long idleEvictMs) {
        this.limitPerSecond = Math.max(0, limitPerSecond);
        this.idleEvictMs = Math.max(WINDOW_MS, idleEvictMs);
    }

    @Override
    public boolean tryAcquire(String key, long nowMs) {
        if (limitPerSecond <= 0 || key == null || key.isBlank()) {
            return true;
        }
        SlidingWindowCounter counter = counters.computeIfAbsent(key, ignored -> new SlidingWindowCounter(nowMs));
        synchronized (counter) {
            long cutoff = nowMs - WINDOW_MS;
            while (!counter.timestamps.isEmpty() && counter.timestamps.peekFirst() <= cutoff) {
                counter.timestamps.pollFirst();
            }
            counter.lastAccessMs = nowMs;
            if (counter.timestamps.size() >= limitPerSecond) {
                return false;
            }
            counter.timestamps.offerLast(nowMs);
            return true;
        }
    }

    @Override
    public void cleanup(long nowMs) {
        for (Map.Entry<String, SlidingWindowCounter> entry : counters.entrySet()) {
            SlidingWindowCounter counter = entry.getValue();
            if (counter == null) {
                continue;
            }
            if (nowMs - counter.lastAccessMs <= idleEvictMs) {
                continue;
            }
            counters.remove(entry.getKey(), counter);
        }
    }

    private static final class SlidingWindowCounter {
        private final ArrayDeque<Long> timestamps = new ArrayDeque<>();
        private volatile long lastAccessMs;

        private SlidingWindowCounter(long nowMs) {
            this.lastAccessMs = nowMs;
        }
    }
}
