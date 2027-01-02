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
