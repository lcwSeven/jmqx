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
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JmqxBenchConfigAndLatencyTest {

    @Test
    void shouldParseBenchmarkDefaultsAndNewFlags() {
        JmqxBenchApplication.BenchConfig defaults = JmqxBenchApplication.BenchConfig.parse(new String[0]);
        assertEquals(0, defaults.durationSeconds);
        assertFalse(defaults.measureLatency);
        assertEquals("wildcard", defaults.subscribeMode);

        JmqxBenchApplication.BenchConfig parsed = JmqxBenchApplication.BenchConfig.parse(new String[]{
            "--host=127.0.0.1",
            "--port=11883",
            "--clients=500",
            "--durationSeconds=20",
            "--measureLatency=true",
            "--subscribeMode=exact",
            "--qos=1"
        });
        assertEquals(11883, parsed.port);
        assertEquals(500, parsed.clientCount);
        assertEquals(20, parsed.durationSeconds);
        assertTrue(parsed.measureLatency);
        assertEquals("exact", parsed.subscribeMode);
        assertEquals(1, parsed.qos);

        JmqxBenchApplication.BenchConfig fallbackMode = JmqxBenchApplication.BenchConfig.parse(new String[]{
            "--subscribeMode=unknown",
            "--durationSeconds=-5"
        });
        assertEquals("wildcard", fallbackMode.subscribeMode);
        assertEquals(0, fallbackMode.durationSeconds);
    }

    @Test
    void shouldComputeLatencyPercentilesAndExtractTimestampHeader() {
        LatencyTracker tracker = new LatencyTracker(200);
        for (int i = 1; i <= 100; i++) {
            tracker.recordNanos(i * 1_000_000L);
        }
        LatencyTracker.LatencySnapshot snap = tracker.snapshot();
        assertEquals(100L, snap.count());
        assertEquals(50.0, snap.p50Ms(), 0.01);
        assertEquals(95.0, snap.p95Ms(), 0.01);
        assertEquals(99.0, snap.p99Ms(), 0.01);
        assertEquals(100.0, snap.maxMs(), 0.01);

        byte[] template = new byte[64];
        long sent = 1_000_000_000L;
        byte[] stamped = LatencyTracker.buildTimestampedPayload(template, sent);
        ByteBuf buf = Unpooled.wrappedBuffer(stamped);
        try {
            assertEquals(2_500_000L, LatencyTracker.extractLatencyNanos(buf, sent + 2_500_000L));
        } finally {
            buf.release();
        }

        ByteBuf plain = Unpooled.wrappedBuffer("plain-payload-without-magic".getBytes());
        try {
            assertEquals(-1L, LatencyTracker.extractLatencyNanos(plain, sent));
        } finally {
            plain.release();
        }
    }
}
