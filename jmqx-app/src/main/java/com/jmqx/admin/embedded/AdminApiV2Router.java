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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.common.SharedSubscription;
import com.jmqx.observability.GracefulDrainController;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.rule.RocksDbRuleStore;
import com.jmqx.rule.RuleDefinition;
import com.jmqx.rule.RuleEngine;
import com.jmqx.rule.sink.JdbcBatchedRuleSink;
import com.jmqx.rule.sink.KafkaBatchedRuleSink;
import com.jmqx.rule.sink.LogRuleSink;
import com.jmqx.rule.sink.RepublishRuleSink;
import com.jmqx.rule.sink.RuleSink;
import com.jmqx.rule.sink.RuleSinkPluginLoader;
import com.jmqx.rule.sink.WebhookRuleSink;
import com.jmqx.rule.sql.RuleSqlException;
import com.jmqx.rule.sql.RuleSqlParser;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.trace.LogTraceManager;
import com.jmqx.trace.LogTraceRule;
import com.jmqx.trace.TraceFilterType;
import com.jmqx.transport.ConnectionMetrics;

import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Modular REST API v2 router (decoupled from the legacy {@link AdminPanelServer} monolith).
 * Covers node status, dynamic cluster membership, hot SQL rule management, and graceful drain control.
 */
public final class AdminApiV2Router {
    private static final Logger LOG = Logger.getLogger(AdminApiV2Router.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final int MAX_RETAINED_PREVIEW_BYTES = 4096;

    private final String nodeId;
    private final String nodeRole;
    private final String nodeIp;
    private final long startedAtMs = System.currentTimeMillis();
    private final ConnectionMetrics connectionMetrics;
    private final SessionRegistry sessionRegistry;
    private final ClusterMembershipRegistry membershipRegistry;
    private final RuleEngine ruleEngine;
    private final MqttBrokerMessageHandler brokerHandler;
    private final GracefulDrainController drainController;
    private final RocksDbRuleStore ruleStore;
    private volatile RuleReplicationGateway ruleReplicationGateway;
    private volatile SubscriptionRegistry subscriptionRegistry;
    private volatile RetainedMessageStore retainedMessageStore;
    private volatile LogTraceManager logTraceManager;
    private volatile int websocketPort = 8083;
    private volatile String websocketPath = "/mqtt";

    public AdminApiV2Router(
        String nodeId,
        String nodeRole,
        String nodeIp,
        ConnectionMetrics connectionMetrics,
        SessionRegistry sessionRegistry,
        ClusterMembershipRegistry membershipRegistry,
        RuleEngine ruleEngine,
        MqttBrokerMessageHandler brokerHandler,
        GracefulDrainController drainController
    ) {
        this(nodeId, nodeRole, nodeIp, connectionMetrics, sessionRegistry, membershipRegistry,
                ruleEngine, brokerHandler, drainController, null);
    }

    public AdminApiV2Router(
        String nodeId,
        String nodeRole,
        String nodeIp,
        ConnectionMetrics connectionMetrics,
        SessionRegistry sessionRegistry,
        ClusterMembershipRegistry membershipRegistry,
        RuleEngine ruleEngine,
        MqttBrokerMessageHandler brokerHandler,
        GracefulDrainController drainController,
        RocksDbRuleStore ruleStore
    ) {
        this.nodeId = nodeId;
        this.nodeRole = nodeRole;
        this.nodeIp = nodeIp;
        this.connectionMetrics = connectionMetrics;
        this.sessionRegistry = sessionRegistry;
        this.membershipRegistry = membershipRegistry;
        this.ruleEngine = ruleEngine;
        this.brokerHandler = brokerHandler;
        this.drainController = drainController;
        this.ruleStore = ruleStore;
    }

    public void setRuleReplicationGateway(RuleReplicationGateway ruleReplicationGateway) {
        this.ruleReplicationGateway = ruleReplicationGateway;
    }

    public void setSubscriptionRegistry(SubscriptionRegistry subscriptionRegistry) {
        this.subscriptionRegistry = subscriptionRegistry;
    }

    public void setRetainedMessageStore(RetainedMessageStore retainedMessageStore) {
        this.retainedMessageStore = retainedMessageStore;
    }

    public void setLogTraceManager(LogTraceManager logTraceManager) {
        this.logTraceManager = logTraceManager;
    }

    public void setWebsocketEndpoint(int websocketPort, String websocketPath) {
        this.websocketPort = websocketPort > 0 ? websocketPort : 8083;
        this.websocketPath = (websocketPath == null || websocketPath.isBlank()) ? "/mqtt" : websocketPath;
    }

    public int loadPersistedRules() {
        if (ruleStore == null || ruleEngine == null) {
            return 0;
        }
        int loaded = 0;
        for (Map.Entry<String, String> entry : ruleStore.loadAll().entrySet()) {
            try {
                JsonNode root = MAPPER.readTree(entry.getValue());
                RuleDefinition definition = parseRuleDefinition(root);
                ruleEngine.registerRule(definition);
                loaded++;
            } catch (Exception exception) {
                LOG.log(Level.WARNING, "[RULE][STORE] skip invalid persisted rule id=" + entry.getKey()
                        + ", error=" + exception.getMessage(), exception);
            }
        }
        return loaded;
    }

    public int loadDeclarativeRules(List<String> ruleJsons) {
        if (ruleEngine == null || ruleJsons == null || ruleJsons.isEmpty()) {
            return 0;
        }
        java.util.Set<String> existingIds = new java.util.HashSet<>();
        for (RuleDefinition def : ruleEngine.listRules()) {
            existingIds.add(def.id());
        }
        int loaded = 0;
        for (String rawJson : ruleJsons) {
            try {
                JsonNode root = MAPPER.readTree(rawJson);
                String id = root.path("id").asText("").trim();
                if (id.isEmpty() || existingIds.contains(id)) {
                    continue;
                }
                RuleDefinition definition = parseRuleDefinition(root);
                ruleEngine.registerRule(definition);
                existingIds.add(id);
                loaded++;
            } catch (Exception exception) {
                LOG.log(Level.WARNING, "[RULE][LOADER] skip invalid declarative rule: " + exception.getMessage(), exception);
            }
        }
        return loaded;
    }

    public void applyReplicatedRuleUpsert(String ruleId, String rawRuleJson) {
        if (ruleEngine == null || rawRuleJson == null || rawRuleJson.isBlank()) {
            return;
        }
        try {
            JsonNode root = MAPPER.readTree(rawRuleJson);
            RuleDefinition definition = parseRuleDefinition(root);
            ruleEngine.registerRule(definition);
            if (ruleStore != null) {
                String resolvedId = (ruleId == null || ruleId.isBlank()) ? definition.id() : ruleId.trim();
                ruleStore.save(resolvedId, MAPPER.writeValueAsString(root));
            }
        } catch (Exception exception) {
            LOG.log(Level.WARNING, "[RULE][REPL] apply upsert failed id=" + ruleId
                    + ", error=" + exception.getMessage(), exception);
        }
    }

    public void applyReplicatedRuleDelete(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return;
        }
        String trimmed = ruleId.trim();
        if (ruleEngine != null) {
            ruleEngine.removeRule(trimmed);
        }
        if (ruleStore != null) {
            ruleStore.delete(trimmed);
        }
    }

    public boolean tryHandle(String method, String path, String body, ResponseWriter writer) {
        return tryHandle(method, path, Map.of(), body, writer);
    }

    public boolean tryHandle(String method, String path, Map<String, String> query, String body, ResponseWriter writer) {
        if (!path.startsWith("/api/v2/")) {
            return false;
        }
        Map<String, String> params = query == null ? Map.of() : query;
        try {
            if ("/api/v2/status".equals(path) && "GET".equals(method)) {
                writeJson(writer, 200, buildStatusMap());
                return true;
            }
            if ("/api/v2/subscriptions".equals(path) && "GET".equals(method)) {
                writeJson(writer, 200, buildSubscriptionsMap(params));
                return true;
            }
            if ("/api/v2/retained".equals(path) && "GET".equals(method)) {
                writeJson(writer, 200, buildRetainedMap(params));
                return true;
            }
            if ("/api/v2/retained/delete".equals(path) && "POST".equals(method)) {
                handleDeleteRetained(body, writer);
                return true;
            }
            if ("/api/v2/traces".equals(path) && "GET".equals(method)) {
                if (logTraceManager == null) {
                    writeJson(writer, 200, Map.of("total", 0, "traces", List.of()));
                    return true;
                }
                List<Map<String, Object>> traces = logTraceManager.listTraces();
                writeJson(writer, 200, Map.of("total", traces.size(), "traces", traces));
                return true;
            }
            if ("/api/v2/traces".equals(path) && "POST".equals(method)) {
                handleCreateTrace(body, writer);
                return true;
            }
            if (path.startsWith("/api/v2/traces/")) {
                handleTraceSubRoute(method, path.substring("/api/v2/traces/".length()), params, writer);
                return true;
            }
            if ("/api/v2/cluster/members".equals(path) && "GET".equals(method)) {
                long now = System.currentTimeMillis();
                List<?> members = membershipRegistry == null ? List.of() : membershipRegistry.activeMembers(now);
                writeJson(writer, 200, Map.of("members", members));
                return true;
            }
            if ("/api/v2/rules".equals(path) && "GET".equals(method)) {
                writeJson(writer, 200, Map.of("rules", buildRulesList()));
                return true;
            }
            if ("/api/v2/rules".equals(path) && "POST".equals(method)) {
                handleUpsertRule(body, writer);
                return true;
            }
            if (path.startsWith("/api/v2/rules/") && "DELETE".equals(method)) {
                String ruleId = path.substring("/api/v2/rules/".length()).trim();
                if (ruleId.isEmpty()) {
                    writeJson(writer, 400, Map.of("error", "rule id is required"));
                    return true;
                }
                RuleReplicationGateway repl = this.ruleReplicationGateway;
                if (repl != null) {
                    repl.deleteRule(ruleId);
                } else {
                    applyReplicatedRuleDelete(ruleId);
                }
                writeJson(writer, 200, Map.of("deleted", true, "id", ruleId));
                return true;
            }
            if ("/api/v2/node/drain".equals(path) && "GET".equals(method)) {
                GracefulDrainController.DrainStatus status = drainController == null
                    ? new GracefulDrainController.DrainStatus(false, 0, 0, 0L, 0L)
                    : drainController.status();
                writeJson(writer, 200, status);
                return true;
            }
            if ("/api/v2/node/drain".equals(path) && "POST".equals(method)) {
                int rate = parseRatePerSecond(body);
                if (drainController == null) {
                    writeJson(writer, 503, Map.of("error", "drain controller unavailable"));
                    return true;
                }
                writeJson(writer, 200, drainController.startDrain(rate));
                return true;
            }
            writeJson(writer, 404, Map.of("error", "not found", "path", path));
            return true;
        } catch (RuleSqlException sqlException) {
            writeJsonQuiet(writer, 400, Map.of("error", "invalid sql", "message", sqlException.getMessage()));
            return true;
        } catch (IllegalArgumentException badRequest) {
            writeJsonQuiet(writer, 400, Map.of("error", badRequest.getMessage()));
            return true;
        } catch (Exception exception) {
            writeJsonQuiet(writer, 500, Map.of("error", exception.getMessage() == null ? "internal error" : exception.getMessage()));
            return true;
        }
    }

    private Map<String, Object> buildStatusMap() {
        Runtime rt = Runtime.getRuntime();
        int activeSubscriptions = 0;
        if (sessionRegistry != null && subscriptionRegistry != null) {
            for (ClientSession session : sessionRegistry.list()) {
                Map<String, Integer> subs = subscriptionRegistry.findSubscriptions(session.clientId());
                if (subs != null) {
                    activeSubscriptions += subs.size();
                }
            }
        }
        int retainedCount = 0;
        if (retainedMessageStore != null) {
            long now = System.currentTimeMillis();
            List<RetainedMessage> allRetained = retainedMessageStore.findByTopicFilter("#");
            if (allRetained != null) {
                for (RetainedMessage msg : allRetained) {
                    if (msg != null && !msg.isExpired(now)) {
                        retainedCount++;
                    }
                }
            }
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("nodeId", nodeId);
        map.put("nodeRole", nodeRole);
        map.put("nodeIp", nodeIp);
        map.put("javaVersion", Runtime.version().toString());
        map.put("activeConnections", connectionMetrics == null ? 0 : connectionMetrics.getActiveConnections());
        map.put("activeSessions", sessionRegistry == null ? 0 : sessionRegistry.list().size());
        map.put("activeSubscriptions", activeSubscriptions);
        map.put("retainedCount", retainedCount);
        map.put("activeTraces", logTraceManager == null ? 0 : logTraceManager.activeTraceCount());
        map.put("inboundBytes", connectionMetrics == null ? 0L : connectionMetrics.getInboundBytes());
        map.put("outboundBytes", connectionMetrics == null ? 0L : connectionMetrics.getOutboundBytes());
        map.put("uptimeMs", Math.max(0L, System.currentTimeMillis() - startedAtMs));
        map.put("websocketPort", websocketPort);
        map.put("websocketPath", websocketPath);
        map.put("draining", drainController != null && drainController.isDraining());
        map.put("heapUsedBytes", rt.totalMemory() - rt.freeMemory());
        map.put("heapMaxBytes", rt.maxMemory());
        map.put("ruleCount", ruleEngine == null ? 0 : ruleEngine.listRules().size());
        return map;
    }

    private Map<String, Object> buildSubscriptionsMap(Map<String, String> query) {
        String clientIdFilter = normalizeFilter(query.get("clientId"));
        String topicFilter = normalizeFilter(query.get("topic"));
        List<Map<String, Object>> items = new ArrayList<>();
        if (sessionRegistry != null && subscriptionRegistry != null) {
            for (ClientSession session : sessionRegistry.list()) {
                if (session == null || session.clientId() == null) {
                    continue;
                }
                if (!clientIdFilter.isEmpty() && !session.clientId().toLowerCase(Locale.ROOT).contains(clientIdFilter)) {
                    continue;
                }
                Map<String, Integer> subs = subscriptionRegistry.findSubscriptions(session.clientId());
                if (subs == null || subs.isEmpty()) {
                    continue;
                }
                for (Map.Entry<String, Integer> entry : subs.entrySet()) {
                    String topic = entry.getKey();
                    if (topic == null) {
                        continue;
                    }
                    if (!topicFilter.isEmpty() && !topic.toLowerCase(Locale.ROOT).contains(topicFilter)) {
                        continue;
                    }
                    SharedSubscription.Parsed shared = SharedSubscription.parse(topic);
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("clientId", session.clientId());
                    row.put("username", session.username() == null ? "" : session.username());
                    row.put("nodeId", nodeId);
                    row.put("topic", topic);
                    row.put("qos", entry.getValue() == null ? 0 : entry.getValue());
                    row.put("sharedGroup", shared == null ? "" : shared.group());
                    row.put("cleanStart", session.cleanStart());
                    row.put("protocolVersion", session.protocolVersion() == null ? "MQTT_3_1_1" : session.protocolVersion().name());
                    items.add(row);
                }
            }
        }
        items.sort(Comparator.comparing((Map<String, Object> row) -> String.valueOf(row.get("clientId")))
                .thenComparing(row -> String.valueOf(row.get("topic"))));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", items.size());
        out.put("subscriptions", items);
        return out;
    }

    private Map<String, Object> buildRetainedMap(Map<String, String> query) {
        String topicFilter = normalizeFilter(query.get("topic"));
        List<Map<String, Object>> items = new ArrayList<>();
        long now = System.currentTimeMillis();
        if (retainedMessageStore != null) {
            List<RetainedMessage> messages = retainedMessageStore.findByTopicFilter("#");
            if (messages != null) {
                for (RetainedMessage msg : messages) {
                    if (msg == null || msg.topic() == null || msg.isExpired(now)) {
                        continue;
                    }
                    if (!topicFilter.isEmpty() && !msg.topic().toLowerCase(Locale.ROOT).contains(topicFilter)) {
                        continue;
                    }
                    byte[] payload = msg.payload() == null ? new byte[0] : msg.payload();
                    boolean truncated = payload.length > MAX_RETAINED_PREVIEW_BYTES;
                    byte[] previewBytes = truncated ? Arrays.copyOf(payload, MAX_RETAINED_PREVIEW_BYTES) : payload;
                    boolean binary = isBinaryPayload(previewBytes);
                    String payloadText = binary ? toHexPreview(previewBytes) : new String(previewBytes, StandardCharsets.UTF_8);

                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("topic", msg.topic());
                    row.put("qos", msg.qos());
                    row.put("payloadSize", payload.length);
                    row.put("payloadText", payloadText);
                    row.put("isBinary", binary);
                    row.put("truncated", truncated);
                    row.put("expireAtMs", msg.expireAtMs());
                    items.add(row);
                }
            }
        }
        items.sort(Comparator.comparing(row -> String.valueOf(row.get("topic"))));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", items.size());
        out.put("messages", items);
        out.put("metrics", retainedMessageStore == null ? Map.of() : retainedMessageStore.metrics());
        return out;
    }

    private void handleCreateTrace(String body, ResponseWriter writer) throws Exception {
        if (logTraceManager == null) {
            writeJson(writer, 503, Map.of("error", "log trace manager unavailable"));
            return;
        }
        JsonNode root = MAPPER.readTree(body == null || body.isBlank() ? "{}" : body);
        String name = root.path("name").asText("").trim();
        TraceFilterType type = TraceFilterType.from(root.path("type").asText("clientid"));
        String filter = root.path("filter").asText("").trim();
        String payloadFormat = root.path("payloadFormat").asText("text").trim();
        long now = System.currentTimeMillis();
        long startAt = root.path("startAt").asLong(0L);
        if (startAt <= 0L) {
            startAt = now;
        }
        long endAt = root.path("endAt").asLong(0L);
        if (endAt <= 0L) {
            int durationMinutes = root.path("durationMinutes").asInt(30);
            if (durationMinutes <= 0) {
                durationMinutes = 30;
            }
            endAt = startAt + Math.min(durationMinutes, 10_080) * 60_000L;
        }
        LogTraceRule rule = logTraceManager.createTrace(name, type, filter, startAt, endAt, payloadFormat);
        writeJson(writer, 200, rule.toSummaryMap(System.currentTimeMillis()));
    }

    private void handleTraceSubRoute(
        String method,
        String suffix,
        Map<String, String> query,
        ResponseWriter writer
    ) throws Exception {
        if (logTraceManager == null) {
            writeJson(writer, 503, Map.of("error", "log trace manager unavailable"));
            return;
        }
        String trimmed = suffix == null ? "" : suffix.trim();
        if (trimmed.isEmpty()) {
            writeJson(writer, 400, Map.of("error", "trace name is required"));
            return;
        }
        int slashIdx = trimmed.indexOf('/');
        if (slashIdx < 0) {
            String name = URLDecoder.decode(trimmed, StandardCharsets.UTF_8);
            if ("DELETE".equals(method)) {
                boolean deleted = logTraceManager.deleteTrace(name);
                if (!deleted) {
                    writeJson(writer, 404, Map.of("error", "trace not found", "name", name));
                    return;
                }
                writeJson(writer, 200, Map.of("deleted", true, "name", name));
                return;
            }
            if ("GET".equals(method)) {
                LogTraceRule rule = logTraceManager.getTrace(name).orElse(null);
                if (rule == null) {
                    writeJson(writer, 404, Map.of("error", "trace not found", "name", name));
                    return;
                }
                writeJson(writer, 200, rule.toSummaryMap(System.currentTimeMillis()));
                return;
            }
            writeJson(writer, 405, Map.of("error", "method not allowed"));
            return;
        }

        String name = URLDecoder.decode(trimmed.substring(0, slashIdx), StandardCharsets.UTF_8);
        String action = trimmed.substring(slashIdx + 1);
        if ("stop".equals(action) && ("POST".equals(method) || "PUT".equals(method))) {
            boolean stopped = logTraceManager.stopTrace(name);
            if (!stopped) {
                writeJson(writer, 404, Map.of("error", "trace not found", "name", name));
                return;
            }
            writeJson(writer, 200, Map.of("stopped", true, "name", name));
            return;
        }
        if ("clear".equals(action) && "POST".equals(method)) {
            boolean cleared = logTraceManager.clearTraceLogs(name);
            if (!cleared) {
                writeJson(writer, 404, Map.of("error", "trace not found", "name", name));
                return;
            }
            writeJson(writer, 200, Map.of("cleared", true, "name", name));
            return;
        }
        if ("logs".equals(action) && "GET".equals(method)) {
            LogTraceRule rule = logTraceManager.getTrace(name).orElse(null);
            if (rule == null) {
                writeJson(writer, 404, Map.of("error", "trace not found", "name", name));
                return;
            }
            String search = query.getOrDefault("search", "");
            String event = query.getOrDefault("event", "all");
            int limit = 500;
            try {
                if (query.containsKey("limit")) {
                    limit = Integer.parseInt(query.get("limit"));
                }
            } catch (NumberFormatException ignored) {
                limit = 500;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("trace", rule.toSummaryMap(System.currentTimeMillis()));
            out.put("entries", rule.snapshotEntries(search, event, limit));
            writeJson(writer, 200, out);
            return;
        }
        if ("download".equals(action) && "GET".equals(method)) {
            LogTraceRule rule = logTraceManager.getTrace(name).orElse(null);
            if (rule == null) {
                writeJson(writer, 404, Map.of("error", "trace not found", "name", name));
                return;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("filename", name + ".log");
            out.put("content", rule.exportLogText());
            writeJson(writer, 200, out);
            return;
        }
        writeJson(writer, 404, Map.of("error", "not found", "path", "/api/v2/traces/" + trimmed));
    }

    private void handleDeleteRetained(String body, ResponseWriter writer) throws Exception {
        if (retainedMessageStore == null) {
            writeJson(writer, 503, Map.of("error", "retained store unavailable"));
            return;
        }
        JsonNode root = MAPPER.readTree(body == null || body.isBlank() ? "{}" : body);
        String topic = root.path("topic").asText("").trim();
        if (topic.isEmpty()) {
            throw new IllegalArgumentException("topic is required");
        }
        retainedMessageStore.saveOrRemove(new RetainedMessage(topic, new byte[0], 0, true));
        writeJson(writer, 200, Map.of("deleted", true, "topic", topic));
    }

    private static String normalizeFilter(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isBinaryPayload(byte[] bytes) {
        int inspectLen = Math.min(bytes.length, 512);
        if (inspectLen == 0) {
            return false;
        }
        try {
            String decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, inspectLen))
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

    private static String toHexPreview(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%02X", bytes[i]));
        }
        return sb.toString();
    }

    private List<Map<String, Object>> buildRulesList() {
        if (ruleEngine == null) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (RuleDefinition def : ruleEngine.listRules()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", def.id());
            item.put("sql", def.sql());
            item.put("enabled", def.enabled());
            item.put("metrics", ruleEngine.metrics(def.id()));
            List<Map<String, Object>> sinks = new ArrayList<>(def.sinks().size());
            for (RuleSink sink : def.sinks()) {
                sinks.add(Map.of("id", sink.id(), "type", sink.type(), "metrics", sink.metrics()));
            }
            item.put("sinks", sinks);
            out.add(item);
        }
        return out;
    }

    private void handleUpsertRule(String body, ResponseWriter writer) throws Exception {
        if (ruleEngine == null) {
            writeJson(writer, 503, Map.of("error", "rule engine unavailable"));
            return;
        }
        JsonNode root = MAPPER.readTree(body == null || body.isBlank() ? "{}" : body);
        String id = root.path("id").asText("").trim();
        String sql = root.path("sql").asText("").trim();
        boolean enabled = !root.has("enabled") || root.path("enabled").asBoolean(true);
        if (id.isEmpty() || sql.isEmpty()) {
            throw new IllegalArgumentException("id and sql are required");
        }
        // Always validate SQL syntax before allocating live sinks or replicating.
        RuleSqlParser.parse(sql);
        String normalizedJson = MAPPER.writeValueAsString(root);
        RuleReplicationGateway repl = this.ruleReplicationGateway;
        if (repl != null) {
            repl.upsertRule(id, normalizedJson);
            writeJson(writer, 200, Map.of("saved", true, "id", id, "enabled", enabled, "replicated", true));
            return;
        }
        RuleDefinition definition = parseRuleDefinition(root);
        ruleEngine.registerRule(definition);
        if (ruleStore != null) {
            ruleStore.save(definition.id(), normalizedJson);
        }
        writeJson(writer, 200, Map.of("saved", true, "id", definition.id(), "enabled", definition.enabled()));
    }

    private RuleDefinition parseRuleDefinition(JsonNode root) {
        String id = root.path("id").asText("").trim();
        String sql = root.path("sql").asText("").trim();
        boolean enabled = !root.has("enabled") || root.path("enabled").asBoolean(true);
        if (id.isEmpty() || sql.isEmpty()) {
            throw new IllegalArgumentException("id and sql are required");
        }
        List<RuleSink> sinks = new ArrayList<>();
        JsonNode sinksNode = root.path("sinks");
        if (sinksNode.isArray()) {
            int idx = 0;
            for (JsonNode sinkNode : sinksNode) {
                String sinkId = sinkNode.path("id").asText(id + "-sink-" + idx++);
                String type = sinkNode.path("type").asText("log").trim().toLowerCase(Locale.ROOT);
                switch (type) {
                    case "republish" -> {
                        String topic = sinkNode.path("topic").asText("").trim();
                        int qos = sinkNode.path("qos").asInt(0);
                        boolean retain = sinkNode.path("retain").asBoolean(false);
                        sinks.add(new RepublishRuleSink(sinkId, topic, qos, retain,
                            (targetTopic, payload, q, r) -> {
                                if (brokerHandler != null) {
                                    brokerHandler.publishRuleRepublish(targetTopic, payload, q, r);
                                }
                            }));
                    }
                    case "webhook" -> {
                        String url = sinkNode.path("url").asText("").trim();
                        int timeoutMs = sinkNode.path("timeoutMs").asInt(3000);
                        Map<String, String> headers = new LinkedHashMap<>();
                        JsonNode headersNode = sinkNode.path("headers");
                        if (headersNode.isObject()) {
                            headersNode.fields().forEachRemaining(e -> headers.put(e.getKey(), e.getValue().asText("")));
                        }
                        sinks.add(new WebhookRuleSink(sinkId, url, headers, timeoutMs));
                    }
                    case "kafka" -> {
                        String bootstrapServers = sinkNode.path("bootstrapServers").asText("").trim();
                        String topic = sinkNode.path("topic").asText("").trim();
                        String keyField = sinkNode.path("keyField").asText("").trim();
                        String acks = sinkNode.path("acks").asText("1").trim();
                        String compressionType = sinkNode.path("compressionType").asText("lz4").trim();
                        sinks.add(new KafkaBatchedRuleSink(sinkId, bootstrapServers, topic, keyField, acks, compressionType));
                    }
                    case "jdbc" -> {
                        String jdbcUrl = sinkNode.path("jdbcUrl").asText("").trim();
                        String username = sinkNode.path("username").asText("");
                        String password = sinkNode.path("password").asText("");
                        String insertSql = sinkNode.path("sql").asText("").trim();
                        int maxPoolSize = sinkNode.path("maxPoolSize").asInt(4);
                        List<String> paramFields = new ArrayList<>();
                        JsonNode paramsNode = sinkNode.path("paramFields");
                        if (paramsNode.isArray()) {
                            for (JsonNode p : paramsNode) {
                                paramFields.add(p.asText(""));
                            }
                        }
                        sinks.add(new JdbcBatchedRuleSink(sinkId, jdbcUrl, username, password, insertSql, paramFields, maxPoolSize));
                    }
                    case "log" -> sinks.add(new LogRuleSink(sinkId));
                    default -> {
                        Map<String, Object> config = MAPPER.convertValue(
                            sinkNode,
                            new TypeReference<Map<String, Object>>() {
                            }
                        );
                        RuleSink spiSink = RuleSinkPluginLoader.load(type, sinkId, config).orElse(null);
                        if (spiSink != null) {
                            sinks.add(spiSink);
                        } else {
                            LOG.warning("[RULE] unknown sink type '" + type + "', falling back to log sink id=" + sinkId);
                            sinks.add(new LogRuleSink(sinkId));
                        }
                    }
                }
            }
        }
        return new RuleDefinition(id, sql, enabled, sinks);
    }

    private static int parseRatePerSecond(String body) {
        if (body == null || body.isBlank()) {
            return GracefulDrainController.DEFAULT_RATE_PER_SECOND;
        }
        try {
            JsonNode root = MAPPER.readTree(body);
            return root.path("ratePerSecond").asInt(GracefulDrainController.DEFAULT_RATE_PER_SECOND);
        } catch (Exception ignored) {
            return GracefulDrainController.DEFAULT_RATE_PER_SECOND;
        }
    }

    private static void writeJson(ResponseWriter writer, int status, Object payload) throws Exception {
        writer.write(status, MAPPER.writeValueAsString(payload));
    }

    private static void writeJsonQuiet(ResponseWriter writer, int status, Object payload) {
        try {
            writer.write(status, MAPPER.writeValueAsString(payload));
        } catch (Exception ignored) {
        }
    }

    @FunctionalInterface
    public interface ResponseWriter {
        void write(int status, String json) throws Exception;
    }

    public interface RuleReplicationGateway {
        void upsertRule(String ruleId, String rawRuleJson);

        void deleteRule(String ruleId);
    }
}
