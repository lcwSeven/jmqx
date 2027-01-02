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

package com.jmqx.trace;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogTraceManagerTest {

    @Test
    void shouldManageLifecycleFilterDimensionsAndPayloadFormats() {
        LogTraceManager manager = new LogTraceManager();
        assertFalse(manager.hasActiveTraces());
        assertEquals(0, manager.activeTraceCount());

        long now = System.currentTimeMillis();
        LogTraceRule topicTrace = manager.createTrace(
            "sensors-trace",
            TraceFilterType.TOPIC,
            "sensors/+/temp",
            now - 1000L,
            now + 60_000L,
            "text"
        );
        manager.createTrace(
            "hex-client",
            TraceFilterType.CLIENT_ID,
            "dev-01",
            now - 1000L,
            now + 60_000L,
            "hex"
        );
        manager.createTrace(
            "hidden-ip",
            TraceFilterType.IP_ADDRESS,
            "10.0.0.8",
            now - 1000L,
            now + 60_000L,
            "hidden"
        );
        manager.createTrace(
            "future-user",
            TraceFilterType.USERNAME,
            "alice",
            now + 60_000L,
            now + 120_000L,
            "text"
        );

        assertTrue(manager.hasActiveTraces());
        assertEquals(3, manager.activeTraceCount());
        assertEquals("waiting", manager.getTrace("future-user").orElseThrow().status(now));

        assertThrows(IllegalArgumentException.class, () ->
            manager.createTrace("sensors-trace", TraceFilterType.TOPIC, "#", now, now + 1000L, "text")
        );

        byte[] payload = "{\"t\":25}".getBytes(StandardCharsets.UTF_8);
        manager.emit("INFO", "mqtt_publish_received", "dev-01", "10.0.0.8", "alice",
            "sensors/room1/temp", 1, false, payload, "packetId=7");
        manager.emit("INFO", "mqtt_publish_received", "system", "127.0.0.1", "",
            "$SYS/dashboard/default/cluster/overview", 0, false, payload, "ignored");

        List<BrokerTraceEvent> topicEntries = topicTrace.snapshotEntries("", "all", 100);
        assertEquals(1, topicEntries.size());
        assertEquals("{\"t\":25}", topicEntries.get(0).payloadPreview());

        List<BrokerTraceEvent> hexEntries = manager.getTrace("hex-client").orElseThrow().snapshotEntries("", "all", 100);
        assertEquals(1, hexEntries.size());
        assertTrue(hexEntries.get(0).payloadPreview().startsWith("7B 22"));

        List<BrokerTraceEvent> hiddenEntries = manager.getTrace("hidden-ip").orElseThrow().snapshotEntries("", "all", 100);
        assertEquals(1, hiddenEntries.size());
        assertEquals("", hiddenEntries.get(0).payloadPreview());

        assertTrue(manager.getTrace("future-user").orElseThrow().snapshotEntries("", "all", 100).isEmpty());

        String exported = topicTrace.exportLogText();
        assertTrue(exported.contains("# name: sensors-trace"));
        assertTrue(exported.contains("sensors/room1/temp"));

        assertTrue(manager.stopTrace("sensors-trace"));
        assertEquals("stopped", topicTrace.status(now));
        manager.emit("INFO", "mqtt_publish_received", "dev-02", "10.0.0.9", "bob",
            "sensors/room2/temp", 0, false, payload, "");
        assertEquals(1, topicTrace.snapshotEntries("", "all", 100).size());

        assertTrue(manager.deleteTrace("sensors-trace"));
        assertTrue(manager.deleteTrace("hex-client"));
        assertTrue(manager.deleteTrace("hidden-ip"));
        assertTrue(manager.deleteTrace("future-user"));
        assertFalse(manager.hasActiveTraces());
    }

    @Test
    void shouldEvictOldestEntriesWhenBufferIsFull() {
        LogTraceManager manager = new LogTraceManager();
        long now = System.currentTimeMillis();
        LogTraceRule rule = manager.createTrace(
            "ring-test",
            TraceFilterType.CLIENT_ID,
            "c1",
            now - 1000L,
            now + 60_000L,
            "text",
            3
        );
        for (int i = 0; i < 5; i++) {
            manager.emit("INFO", "mqtt_publish_received", "c1", "127.0.0.1", "u",
                "t/" + i, 0, false, ("m" + i).getBytes(StandardCharsets.UTF_8), "");
        }
        List<BrokerTraceEvent> entries = rule.snapshotEntries("", "all", 10);
        assertEquals(3, entries.size());
        assertEquals("t/2", entries.get(0).topic());
        assertEquals("t/4", entries.get(2).topic());
        assertEquals(2L, rule.toSummaryMap(now).get("droppedCount"));
        assertEquals(5L, rule.toSummaryMap(now).get("matchedCount"));

        rule.clearEntries();
        assertTrue(rule.snapshotEntries("", "all", 10).isEmpty());
    }

    @Test
    void shouldNotInvokeLazySuppliersWhenNoRuleMatches() {
        LogTraceManager manager = new LogTraceManager();
        long now = System.currentTimeMillis();
        LogTraceRule r1 = manager.createTrace("t1", TraceFilterType.CLIENT_ID, "target", now - 1000L, now + 60_000L, "text");
        LogTraceRule r2 = manager.createTrace("t2", TraceFilterType.TOPIC, "sensors/#", now - 1000L, now + 60_000L, "text");

        AtomicInteger ipCalls = new AtomicInteger();
        AtomicInteger userCalls = new AtomicInteger();
        AtomicInteger payloadCalls = new AtomicInteger();
        AtomicInteger detailCalls = new AtomicInteger();

        // Non-matching event must not resolve any lazy supplier.
        manager.emitLazy(
            "INFO",
            "mqtt_publish_received",
            "other-client",
            () -> {
                ipCalls.incrementAndGet();
                return "127.0.0.1";
            },
            () -> {
                userCalls.incrementAndGet();
                return "alice";
            },
            "logs/info",
            0,
            false,
            () -> {
                payloadCalls.incrementAndGet();
                return "abc".getBytes(StandardCharsets.UTF_8);
            },
            () -> {
                detailCalls.incrementAndGet();
                return "packetId=1";
            }
        );
        assertEquals(0, ipCalls.get());
        assertEquals(0, userCalls.get());
        assertEquals(0, payloadCalls.get());
        assertEquals(0, detailCalls.get());

        // Matching both rules resolves each supplier exactly once.
        manager.emitLazy(
            "INFO",
            "mqtt_publish_received",
            "target",
            () -> {
                ipCalls.incrementAndGet();
                return "10.0.0.1";
            },
            () -> {
                userCalls.incrementAndGet();
                return "bob";
            },
            "sensors/1",
            1,
            false,
            () -> {
                payloadCalls.incrementAndGet();
                return "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            },
            () -> {
                detailCalls.incrementAndGet();
                return "packetId=9";
            }
        );
        assertEquals(1, ipCalls.get());
        assertEquals(1, userCalls.get());
        assertEquals(1, payloadCalls.get());
        assertEquals(1, detailCalls.get());
        assertEquals(1, r1.snapshotEntries("", "all", 10).size());
        assertEquals(1, r2.snapshotEntries("", "all", 10).size());
    }
}
