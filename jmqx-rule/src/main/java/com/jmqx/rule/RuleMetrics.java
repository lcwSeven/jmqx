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
