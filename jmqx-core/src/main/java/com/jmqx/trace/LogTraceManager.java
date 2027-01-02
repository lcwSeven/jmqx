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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Thread-safe registry for live broker log traces.
 *
 * <p>When no trace rules exist, {@link #hasActiveTraces()} exits after a single volatile read so
 * the broker hot path incurs zero allocations and negligible overhead.</p>
 */
public final class LogTraceManager {
    public static final int MAX_TRACES = 32;
    private static final Pattern NAME_PATTERN = Pattern.compile("[a-zA-Z0-9._-]{1,64}");
    private static final String DASHBOARD_TOPIC_PREFIX = "$SYS/dashboard/";

    private final CopyOnWriteArrayList<LogTraceRule> rules = new CopyOnWriteArrayList<>();
    private volatile boolean anyRulePresent;

    public boolean hasActiveTraces() {
        if (!anyRulePresent) {
            return false;
        }
        long now = System.currentTimeMillis();
        for (LogTraceRule rule : rules) {
            if (rule.isRunning(now)) {
                return true;
            }
        }
        return false;
    }

    public int activeTraceCount() {
        if (!anyRulePresent) {
            return 0;
        }
        long now = System.currentTimeMillis();
        int count = 0;
        for (LogTraceRule rule : rules) {
            if (rule.isRunning(now)) {
                count++;
            }
        }
        return count;
    }

    public LogTraceRule createTrace(
        String name,
        TraceFilterType type,
        String filter,
        long startAtMs,
        long endAtMs,
        String payloadFormat
    ) {
        return createTrace(name, type, filter, startAtMs, endAtMs, payloadFormat, LogTraceRule.DEFAULT_MAX_ENTRIES);
    }

    public synchronized LogTraceRule createTrace(
        String name,
        TraceFilterType type,
        String filter,
        long startAtMs,
        long endAtMs,
        String payloadFormat,
        int maxEntries
    ) {
        String trimmedName = name == null ? "" : name.trim();
        if (!NAME_PATTERN.matcher(trimmedName).matches()) {
            throw new IllegalArgumentException("trace name must match [a-zA-Z0-9._-]{1,64}");
        }
        if (type == null) {
            throw new IllegalArgumentException("trace filter type is required");
        }
        String trimmedFilter = filter == null ? "" : filter.trim();
        if (trimmedFilter.isEmpty()) {
            throw new IllegalArgumentException("trace filter value is required");
        }
        if (endAtMs <= startAtMs) {
            throw new IllegalArgumentException("endAt must be greater than startAt");
        }
        if (rules.size() >= MAX_TRACES) {
            throw new IllegalArgumentException("maximum number of traces (" + MAX_TRACES + ") reached");
        }
        for (LogTraceRule existing : rules) {
            if (existing.name().equals(trimmedName)) {
                throw new IllegalArgumentException("trace already exists: " + trimmedName);
            }
        }
        LogTraceRule rule = new LogTraceRule(
            trimmedName,
            type,
            trimmedFilter,
            startAtMs,
            endAtMs,
            payloadFormat,
            maxEntries,
            System.currentTimeMillis()
        );
        rules.add(rule);
        anyRulePresent = true;
        return rule;
    }

    public List<Map<String, Object>> listTraces() {
        long now = System.currentTimeMillis();
        List<LogTraceRule> copy = new ArrayList<>(rules);
        copy.sort(Comparator.comparingLong(LogTraceRule::createdAtMs).reversed());
        List<Map<String, Object>> out = new ArrayList<>(copy.size());
        for (LogTraceRule rule : copy) {
            out.add(rule.toSummaryMap(now));
        }
        return out;
    }

    public Optional<LogTraceRule> getTrace(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        for (LogTraceRule rule : rules) {
            if (rule.name().equals(name)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    public synchronized boolean stopTrace(String name) {
        Optional<LogTraceRule> existing = getTrace(name);
        if (existing.isEmpty()) {
            return false;
        }
        existing.get().stop();
        return true;
    }

    public synchronized boolean deleteTrace(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        boolean removed = rules.removeIf(rule -> rule.name().equals(name));
        anyRulePresent = !rules.isEmpty();
        return removed;
    }

    public boolean clearTraceLogs(String name) {
        Optional<LogTraceRule> existing = getTrace(name);
        if (existing.isEmpty()) {
            return false;
        }
        existing.get().clearEntries();
        return true;
    }

    public void emit(
        String level,
        String event,
        String clientId,
        String clientIp,
        String username,
        String topic,
        int qos,
        boolean retain,
        byte[] payloadBytes,
        String detail
    ) {
        if (!anyRulePresent) {
            return;
        }
        if ("system".equals(clientId) && topic != null && topic.startsWith(DASHBOARD_TOPIC_PREFIX)) {
            return;
        }
        long now = System.currentTimeMillis();
        for (LogTraceRule rule : rules) {
            if (!rule.isRunning(now)) {
                continue;
            }
            if (rule.matches(clientId, clientIp, username, topic)) {
                rule.record(now, level, event, clientId, clientIp, username, topic, qos, retain, payloadBytes, detail);
            }
        }
    }

    /**
     * Emits a trace event while deferring expensive metadata/payload allocations until a running rule matches.
     */
    public void emitLazy(
        String level,
        String event,
        String clientId,
        Supplier<String> clientIpSupplier,
        Supplier<String> usernameSupplier,
        String topic,
        int qos,
        boolean retain,
        Supplier<byte[]> payloadSupplier,
        Supplier<String> detailSupplier
    ) {
        if (!anyRulePresent) {
            return;
        }
        if ("system".equals(clientId) && topic != null && topic.startsWith(DASHBOARD_TOPIC_PREFIX)) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean ipResolved = false;
        boolean userResolved = false;
        boolean payloadResolved = false;
        boolean detailResolved = false;
        String resolvedIp = "";
        String resolvedUser = "";
        byte[] resolvedPayload = null;
        String resolvedDetail = "";

        for (LogTraceRule rule : rules) {
            if (!rule.isRunning(now)) {
                continue;
            }
            boolean matched = switch (rule.type()) {
                case CLIENT_ID -> rule.filter().equals(clientId);
                case TOPIC -> rule.matches(clientId, "", "", topic);
                case IP_ADDRESS -> {
                    if (!ipResolved) {
                        resolvedIp = clientIpSupplier == null ? "" : safeString(clientIpSupplier.get());
                        ipResolved = true;
                    }
                    yield rule.filter().equals(resolvedIp);
                }
                case USERNAME -> {
                    if (!userResolved) {
                        resolvedUser = usernameSupplier == null ? "" : safeString(usernameSupplier.get());
                        userResolved = true;
                    }
                    yield rule.filter().equals(resolvedUser);
                }
            };
            if (!matched) {
                continue;
            }
            if (!ipResolved) {
                resolvedIp = clientIpSupplier == null ? "" : safeString(clientIpSupplier.get());
                ipResolved = true;
            }
            if (!userResolved) {
                resolvedUser = usernameSupplier == null ? "" : safeString(usernameSupplier.get());
                userResolved = true;
            }
            if (!payloadResolved) {
                resolvedPayload = payloadSupplier == null ? null : payloadSupplier.get();
                payloadResolved = true;
            }
            if (!detailResolved) {
                resolvedDetail = detailSupplier == null ? "" : safeString(detailSupplier.get());
                detailResolved = true;
            }
            rule.record(
                now,
                level,
                event,
                clientId,
                resolvedIp,
                resolvedUser,
                topic,
                qos,
                retain,
                resolvedPayload,
                resolvedDetail
            );
        }
    }

    private static String safeString(String value) {
        return value == null ? "" : value;
    }
}
