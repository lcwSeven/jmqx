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

package com.jmqx.admin.embedded;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Slowing down password guessing against the console.
 *
 * <p>Failures are counted per client address inside a window. Once an address reaches
 * {@code maxFailures} it is locked out for {@code baseLockSeconds}, doubling with every further
 * failure up to {@code maxLockSeconds}; a success clears its record. A global record guards against
 * the same password being tried from many addresses at once. Locking is per address (not per
 * account) so that a third party cannot lock the real admin out by spraying wrong passwords.</p>
 *
 * @author liucaiwen
 */
public final class LoginThrottle {
    private static final int MAX_TRACKED = 10_000;

    private final int maxFailures;
    private final long windowMs;
    private final long baseLockMs;
    private final long maxLockMs;
    private final ConcurrentMap<String, Record> byClient = new ConcurrentHashMap<>();
    private final Record global = new Record();

    public LoginThrottle(int maxFailures, long windowSeconds, long baseLockSeconds, long maxLockSeconds) {
        this.maxFailures = Math.max(1, maxFailures);
        this.windowMs = Math.max(1L, windowSeconds) * 1000L;
        this.baseLockMs = Math.max(1L, baseLockSeconds) * 1000L;
        this.maxLockMs = Math.max(this.baseLockMs, maxLockSeconds * 1000L);
    }

    /** Seconds until a login from the client is accepted again; 0 when it is not locked out. */
    public long retryAfterSeconds(String clientKey) {
        long now = System.currentTimeMillis();
        long lockedUntil = Math.max(record(clientKey).lockedUntil(now), global.lockedUntil(now));
        return Math.max(0L, (lockedUntil - now + 999L) / 1000L);
    }

    public void recordFailure(String clientKey) {
        long now = System.currentTimeMillis();
        record(clientKey).failed(now);
        global.failed(now);
    }

    public void recordSuccess(String clientKey) {
        Record record = byClient.get(key(clientKey));
        if (record != null) {
            record.reset();
        }
    }

    /** Failures remembered for the client inside the window (diagnostics and tests). */
    public int failures(String clientKey) {
        return record(clientKey).failuresInWindow(System.currentTimeMillis());
    }

    private Record record(String clientKey) {
        String key = key(clientKey);
        if (byClient.size() >= MAX_TRACKED && !byClient.containsKey(key)) {
            // Bound memory under a flood of distinct addresses; the global record still applies.
            byClient.clear();
        }
        return byClient.computeIfAbsent(key, ignored -> new Record());
    }

    private static String key(String clientKey) {
        return clientKey == null || clientKey.isBlank() ? "unknown" : clientKey.trim();
    }

    private final class Record {
        private final AtomicInteger failures = new AtomicInteger();
        private final AtomicLong windowStartMs = new AtomicLong();
        private final AtomicLong lockedUntilMs = new AtomicLong();

        void failed(long now) {
            long start = windowStartMs.get();
            if (now - start > windowMs) {
                windowStartMs.compareAndSet(start, now);
                failures.set(0);
            }
            int count = failures.incrementAndGet();
            if (count >= maxFailures) {
                long lock = Math.min(maxLockMs, baseLockMs << Math.min(20, count - maxFailures));
                lockedUntilMs.updateAndGet(current -> Math.max(current, now + lock));
            }
        }

        void reset() {
            failures.set(0);
            lockedUntilMs.set(0L);
            windowStartMs.set(0L);
        }

        int failuresInWindow(long now) {
            return now - windowStartMs.get() > windowMs ? 0 : failures.get();
        }

        long lockedUntil(long now) {
            return lockedUntilMs.get() > now ? lockedUntilMs.get() : 0L;
        }
    }
}
