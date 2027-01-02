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

import com.jmqx.common.TopicMatcher;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded in-memory trace rule that matches live broker events and stores formatted entries.
 */
public final class LogTraceRule {
    public static final int DEFAULT_MAX_ENTRIES = 2000;
    public static final int MAX_PAYLOAD_PREVIEW_BYTES = 512;

    private final String name;
    private final TraceFilterType type;
    private final String filter;
    private final long startAtMs;
    private final long endAtMs;
    private final String payloadFormat;
    private final int maxEntries;
    private final long createdAtMs;

    private volatile boolean stoppedManually;
    private final Deque<BrokerTraceEvent> entries = new ArrayDeque<>();
    private final AtomicLong matchedCount = new AtomicLong();
    private final AtomicLong droppedCount = new AtomicLong();
    private final AtomicLong logSizeBytes = new AtomicLong();

    public LogTraceRule(
        String name,
        TraceFilterType type,
        String filter,
        long startAtMs,
        long endAtMs,
        String payloadFormat,
        int maxEntries,
        long createdAtMs
    ) {
        this.name = name;
        this.type = type;
        this.filter = filter;
        this.startAtMs = startAtMs;
        this.endAtMs = endAtMs;
        this.payloadFormat = normalizePayloadFormat(payloadFormat);
        this.maxEntries = maxEntries > 0 ? maxEntries : DEFAULT_MAX_ENTRIES;
        this.createdAtMs = createdAtMs;
    }

    public String name() {
        return name;
    }

    public TraceFilterType type() {
        return type;
    }

    public String filter() {
        return filter;
    }

    public long startAtMs() {
        return startAtMs;
    }

    public long endAtMs() {
        return endAtMs;
    }

    public String payloadFormat() {
        return payloadFormat;
    }

    public int maxEntries() {
        return maxEntries;
    }

    public long createdAtMs() {
        return createdAtMs;
    }

    public String status(long nowMs) {
        if (stoppedManually || nowMs >= endAtMs) {
            return "stopped";
        }
        if (nowMs < startAtMs) {
            return "waiting";
        }
        return "running";
    }

    public boolean isRunning(long nowMs) {
        return "running".equals(status(nowMs));
    }

    public void stop() {
        this.stoppedManually = true;
    }

    public boolean matches(String clientId, String clientIp, String username, String topic) {
        return switch (type) {
            case CLIENT_ID -> filter.equals(clientId);
            case TOPIC -> topic != null && !topic.isEmpty() && TopicMatcher.matches(filter, topic);
            case IP_ADDRESS -> filter.equals(clientIp);
            case USERNAME -> filter.equals(username);
        };
    }

    public void record(
        long timestampMs,
        String level,
        String event,
        String clientId,
        String clientIp,
        String username,
        String topic,
        int qos,
        boolean retain,
        byte[] rawPayload,
        String detail
    ) {
        int payloadSize = rawPayload == null ? 0 : rawPayload.length;
        String preview = formatPayload(rawPayload, payloadFormat);
        BrokerTraceEvent traceEvent = new BrokerTraceEvent(
            timestampMs,
            level == null || level.isBlank() ? "INFO" : level,
            event == null ? "" : event,
            nullToEmpty(clientId),
            nullToEmpty(clientIp),
            nullToEmpty(username),
            nullToEmpty(topic),
            qos,
            retain,
            payloadSize,
            preview,
            nullToEmpty(detail)
        );
        int estimatedBytes = traceEvent.formatLine().getBytes(StandardCharsets.UTF_8).length + 1;
        synchronized (entries) {
            if (entries.size() >= maxEntries) {
                BrokerTraceEvent evicted = entries.pollFirst();
                if (evicted != null) {
                    int evictedBytes = evicted.formatLine().getBytes(StandardCharsets.UTF_8).length + 1;
                    logSizeBytes.updateAndGet(v -> Math.max(0L, v - evictedBytes));
                    droppedCount.incrementAndGet();
                }
            }
            entries.addLast(traceEvent);
        }
        matchedCount.incrementAndGet();
        logSizeBytes.addAndGet(estimatedBytes);
    }

    public List<BrokerTraceEvent> snapshotEntries(String search, String eventFilter, int limit) {
        int effectiveLimit = limit <= 0 ? 500 : Math.min(limit, maxEntries);
        String normSearch = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        String normEvent = eventFilter == null ? "" : eventFilter.trim().toLowerCase(Locale.ROOT);
        boolean filterEvent = !normEvent.isEmpty() && !"all".equals(normEvent);

        List<BrokerTraceEvent> matched = new ArrayList<>();
        synchronized (entries) {
            for (BrokerTraceEvent entry : entries) {
                if (filterEvent && !entry.event().toLowerCase(Locale.ROOT).equals(normEvent)) {
                    continue;
                }
                if (!normSearch.isEmpty() && !entry.formatLine().toLowerCase(Locale.ROOT).contains(normSearch)) {
                    continue;
                }
                matched.add(entry);
            }
        }
        if (matched.size() <= effectiveLimit) {
            return matched;
        }
        return new ArrayList<>(matched.subList(matched.size() - effectiveLimit, matched.size()));
    }

    public void clearEntries() {
        synchronized (entries) {
            entries.clear();
        }
        logSizeBytes.set(0L);
    }

    public String exportLogText() {
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder(512);
        sb.append("# JMQX Log Trace Export\n");
        sb.append("# name: ").append(name).append('\n');
        sb.append("# filter: ").append(type.wireValue()).append('=').append(filter).append('\n');
        sb.append("# status: ").append(status(now)).append('\n');
        sb.append("# window: ").append(Instant.ofEpochMilli(startAtMs))
            .append(" -> ").append(Instant.ofEpochMilli(endAtMs)).append('\n');
        sb.append("# payloadFormat: ").append(payloadFormat).append('\n');
        sb.append("# exportedAt: ").append(Instant.ofEpochMilli(now)).append("\n\n");
        synchronized (entries) {
            for (BrokerTraceEvent entry : entries) {
                sb.append(entry.formatLine()).append('\n');
            }
        }
        return sb.toString();
    }

    public Map<String, Object> toSummaryMap(long nowMs) {
        int currentEntries;
        synchronized (entries) {
            currentEntries = entries.size();
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.put("type", type.wireValue());
        map.put("filter", filter);
        map.put("status", status(nowMs));
        map.put("startAt", startAtMs);
        map.put("endAt", endAtMs);
        map.put("createdAt", createdAtMs);
        map.put("payloadFormat", payloadFormat);
        map.put("maxEntries", maxEntries);
        map.put("entryCount", currentEntries);
        map.put("matchedCount", matchedCount.get());
        map.put("droppedCount", droppedCount.get());
        map.put("logSizeBytes", logSizeBytes.get());
        return map;
    }

    private static String normalizePayloadFormat(String raw) {
        if (raw == null || raw.isBlank()) {
            return "text";
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        return switch (norm) {
            case "hex" -> "hex";
            case "hidden", "none" -> "hidden";
            default -> "text";
        };
    }

    private static String formatPayload(byte[] payload, String format) {
        if (payload == null || payload.length == 0 || "hidden".equals(format)) {
            return "";
        }
        boolean truncated = payload.length > MAX_PAYLOAD_PREVIEW_BYTES;
        byte[] slice = truncated ? Arrays.copyOf(payload, MAX_PAYLOAD_PREVIEW_BYTES) : payload;
        if ("hex".equals(format) || isBinary(slice)) {
            String hex = toHex(slice);
            return truncated ? hex + " ..." : hex;
        }
        String text = new String(slice, StandardCharsets.UTF_8)
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\t", "\\t");
        return truncated ? text + "..." : text;
    }

    private static boolean isBinary(byte[] bytes) {
        try {
            String decoded = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();
            for (int i = 0; i < decoded.length(); i++) {
                char c = decoded.charAt(i);
                if (c < 0x20 && c != '\t' && c != '\r' && c != '\n') {
                    return true;
                }
            }
            return false;
        } catch (CharacterCodingException ignored) {
            return true;
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%02X", bytes[i]));
        }
        return sb.toString();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
