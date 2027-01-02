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

package com.jmqx.bench;

import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Thread-safe bounded ring sampler for publish-to-receive end-to-end latency percentiles.
 */
final class LatencyTracker {
    static final long LATENCY_MAGIC = 0x4A4D51584C415401L;
    static final int HEADER_BYTES = 16;
    private static final int DEFAULT_CAPACITY = 200_000;

    private final AtomicLongArray samplesMicros;
    private final int capacity;
    private final AtomicLong totalCount = new AtomicLong(0L);
    private final AtomicLong maxNanos = new AtomicLong(0L);

    LatencyTracker() {
        this(DEFAULT_CAPACITY);
    }

    LatencyTracker(int capacity) {
        this.capacity = Math.max(capacity, 1);
        this.samplesMicros = new AtomicLongArray(this.capacity);
    }

    void recordNanos(long latencyNanos) {
        if (latencyNanos < 0L) {
            return;
        }
        long index = totalCount.getAndIncrement();
        samplesMicros.set((int) (index % capacity), latencyNanos / 1_000L);
        maxNanos.accumulateAndGet(latencyNanos, Math::max);
    }

    LatencySnapshot snapshot() {
        long count = totalCount.get();
        if (count == 0L) {
            return new LatencySnapshot(0L, 0.0, 0.0, 0.0, 0.0);
        }
        int n = (int) Math.min(count, capacity);
        long[] copy = new long[n];
        for (int i = 0; i < n; i++) {
            copy[i] = samplesMicros.get(i);
        }
        Arrays.sort(copy);
        return new LatencySnapshot(
            count,
            percentileMs(copy, 0.50),
            percentileMs(copy, 0.95),
            percentileMs(copy, 0.99),
            maxNanos.get() / 1_000_000.0
        );
    }

    static byte[] buildTimestampedPayload(byte[] template, long nowNanos) {
        byte[] copy = template.clone();
        if (copy.length < HEADER_BYTES) {
            return copy;
        }
        putLongBigEndian(copy, 0, LATENCY_MAGIC);
        putLongBigEndian(copy, 8, nowNanos);
        return copy;
    }

    static long extractLatencyNanos(ByteBuf payload, long nowNanos) {
        if (payload == null || payload.readableBytes() < HEADER_BYTES) {
            return -1L;
        }
        int idx = payload.readerIndex();
        if (payload.getLong(idx) != LATENCY_MAGIC) {
            return -1L;
        }
        long sentNanos = payload.getLong(idx + 8);
        long delta = nowNanos - sentNanos;
        return delta >= 0L ? delta : -1L;
    }

    private static double percentileMs(long[] sortedMicros, double quantile) {
        int rank = (int) Math.ceil(quantile * sortedMicros.length) - 1;
        int bounded = Math.max(0, Math.min(sortedMicros.length - 1, rank));
        return sortedMicros[bounded] / 1_000.0;
    }

    private static void putLongBigEndian(byte[] target, int offset, long value) {
        for (int i = 7; i >= 0; i--) {
            target[offset + i] = (byte) (value & 0xFFL);
            value >>>= 8;
        }
    }

    record LatencySnapshot(long count, double p50Ms, double p95Ms, double p99Ms, double maxMs) {
    }
}
