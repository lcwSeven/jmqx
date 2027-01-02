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

import com.jmqx.common.TopicMatcher;
import com.jmqx.rule.sink.RuleSink;
import com.jmqx.rule.sql.CompiledRuleSql;
import com.jmqx.rule.sql.RuleSqlParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQL rule engine runtime.
 * The publish hot path uses an immutable index snapshot (Tier 1 exact-topic hash table + Tier 2 wildcard filter list)
 * for lock-free, reflection-free matching, and dispatches matches to isolated micro-batch sinks in O(1) non-blocking time.
 */
public final class RuleEngine implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(RuleEngine.class.getName());
    private static final CompiledSnapshot EMPTY_SNAPSHOT =
        new CompiledSnapshot(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(), false);

    private final Object mutationLock = new Object();
    private final Map<String, RuleDefinition> definitions = new LinkedHashMap<>();
    private final AtomicReference<CompiledSnapshot> snapshotRef = new AtomicReference<>(EMPTY_SNAPSHOT);

    public boolean hasEnabledRules() {
        return snapshotRef.get().hasEnabledRules();
    }

    public void registerRule(RuleDefinition definition) {
        if (definition == null || definition.id() == null || definition.id().isBlank()) {
            throw new IllegalArgumentException("rule id is required");
        }
        CompiledRuleSql compiledSql = RuleSqlParser.parse(definition.sql());
        synchronized (mutationLock) {
            RuleDefinition previous = definitions.put(definition.id(), definition);
            if (previous != null && previous != definition) {
                closeSinks(previous.sinks(), definition.sinks());
            }
            rebuildSnapshot(definition.id(), compiledSql);
        }
    }

    public void removeRule(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return;
        }
        synchronized (mutationLock) {
            RuleDefinition removed = definitions.remove(ruleId);
            if (removed != null) {
                closeSinks(removed.sinks(), List.of());
                rebuildSnapshot(null, null);
            }
        }
    }

    /**
     * Swaps the whole rule set. Every rule is compiled first: one invalid SQL must leave the previous
     * set untouched instead of an engine without rules.
     */
    public void replaceRules(List<RuleDefinition> newRules) {
        Map<String, RuleDefinition> validated = new LinkedHashMap<>();
        if (newRules != null) {
            for (RuleDefinition rule : newRules) {
                if (rule == null || rule.id() == null || rule.id().isBlank()) {
                    continue;
                }
                RuleSqlParser.parse(rule.sql());
                validated.put(rule.id(), rule);
            }
        }
        synchronized (mutationLock) {
            Map<String, RuleDefinition> old = new LinkedHashMap<>(definitions);
            definitions.clear();
            definitions.putAll(validated);
            rebuildSnapshot(null, null);
            Set<RuleSink> activeSinks = new LinkedHashSet<>();
            definitions.values().forEach(def -> activeSinks.addAll(def.sinks()));
            old.values().forEach(def -> def.sinks().forEach(sink -> {
                if (!activeSinks.contains(sink)) {
                    safeClose(sink);
                }
            }));
        }
    }

    public List<RuleDefinition> listRules() {
        synchronized (mutationLock) {
            return List.copyOf(definitions.values());
        }
    }

    public RuleMetrics.Snapshot metrics(String ruleId) {
        CompiledRule rule = snapshotRef.get().byId().get(ruleId);
        return rule == null ? new RuleMetrics.Snapshot(0L, 0L, 0L) : rule.metrics().snapshot();
    }

    public void onPublish(RuleMessage message) {
        CompiledSnapshot snapshot = snapshotRef.get();
        if (!snapshot.hasEnabledRules() || message == null || message.topic() == null || message.topic().isBlank()) {
            return;
        }
        String topic = message.topic();
        List<CompiledRule> exactRules = snapshot.exactByTopic().get(topic);
        List<CompiledRule> wildcardRules = snapshot.wildcardRules();
        if ((exactRules == null || exactRules.isEmpty()) && wildcardRules.isEmpty()) {
            return;
        }

        RuleEvalContext ctx = null;
        if (exactRules != null) {
            for (CompiledRule rule : exactRules) {
                ctx = evaluateAndDispatch(rule, message, ctx);
            }
        }
        if (!wildcardRules.isEmpty()) {
            for (CompiledRule rule : wildcardRules) {
                if (!matchesAnyFilter(rule.sql().fromTopicFilters(), topic)) {
                    continue;
                }
                ctx = evaluateAndDispatch(rule, message, ctx);
            }
        }
    }

    private RuleEvalContext evaluateAndDispatch(CompiledRule rule, RuleMessage message, RuleEvalContext ctx) {
        if (ctx == null) {
            ctx = new RuleEvalContext(message);
        }
        rule.metrics().recordEvaluated();
        try {
            Map<String, Object> projected = rule.sql().evaluate(ctx);
            if (projected == null) {
                return ctx;
            }
            rule.metrics().recordMatched();
            RuleActionEvent event = new RuleActionEvent(
                rule.definition().id(),
                message.topic(),
                message.clientId(),
                projected,
                message.timestampMs()
            );
            for (RuleSink sink : rule.definition().sinks()) {
                sink.accept(event);
            }
        } catch (Throwable throwable) {
            rule.metrics().recordFailed();
            LOG.log(Level.WARNING, "[RULE] eval failed ruleId=" + rule.definition().id()
                + ", topic=" + message.topic(), throwable);
        }
        return ctx;
    }

    private void rebuildSnapshot(String precompiledId, CompiledRuleSql precompiledSql) {
        if (definitions.isEmpty()) {
            snapshotRef.set(EMPTY_SNAPSHOT);
            return;
        }
        Map<String, CompiledRule> oldById = snapshotRef.get().byId();
        Map<String, CompiledRule> byId = new LinkedHashMap<>();
        Map<String, List<CompiledRule>> exact = new HashMap<>();
        List<CompiledRule> wildcards = new ArrayList<>();
        boolean anyEnabled = false;

        for (RuleDefinition def : definitions.values()) {
            CompiledRuleSql sql = def.id().equals(precompiledId) && precompiledSql != null
                ? precompiledSql
                : RuleSqlParser.parse(def.sql());
            CompiledRule existing = oldById.get(def.id());
            RuleMetrics metrics = existing == null ? new RuleMetrics() : existing.metrics();
            CompiledRule compiled = new CompiledRule(def, sql, metrics);
            byId.put(def.id(), compiled);
            if (!def.enabled()) {
                continue;
            }
            anyEnabled = true;
            boolean hasWildcard = false;
            for (String filter : sql.fromTopicFilters()) {
                if (TopicMatcher.hasWildcard(filter)) {
                    hasWildcard = true;
                } else {
                    exact.computeIfAbsent(filter, ignored -> new ArrayList<>()).add(compiled);
                }
            }
            if (hasWildcard) {
                wildcards.add(compiled);
            }
        }

        Map<String, List<CompiledRule>> immutableExact = new HashMap<>(exact.size());
        exact.forEach((topic, list) -> immutableExact.put(topic, List.copyOf(list)));
        snapshotRef.set(new CompiledSnapshot(
            Collections.unmodifiableMap(byId),
            Collections.unmodifiableMap(immutableExact),
            List.copyOf(wildcards),
            anyEnabled
        ));
    }

    private static boolean matchesAnyFilter(List<String> filters, String topic) {
        for (String filter : filters) {
            if (TopicMatcher.hasWildcard(filter) && TopicMatcher.matches(filter, topic)) {
                return true;
            }
        }
        return false;
    }

    private static void closeSinks(List<RuleSink> oldSinks, List<RuleSink> keepSinks) {
        for (RuleSink sink : oldSinks) {
            if (!keepSinks.contains(sink)) {
                safeClose(sink);
            }
        }
    }

    private static void safeClose(RuleSink sink) {
        if (sink == null) {
            return;
        }
        try {
            sink.close();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void close() {
        synchronized (mutationLock) {
            for (RuleDefinition def : definitions.values()) {
                closeSinks(def.sinks(), List.of());
            }
            definitions.clear();
            snapshotRef.set(EMPTY_SNAPSHOT);
        }
    }

    private record CompiledRule(RuleDefinition definition, CompiledRuleSql sql, RuleMetrics metrics) {
    }

    private record CompiledSnapshot(
        Map<String, CompiledRule> byId,
        Map<String, List<CompiledRule>> exactByTopic,
        List<CompiledRule> wildcardRules,
        boolean hasEnabledRules
    ) {
    }
}
