package com.jmqx.admin.embedded;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.observability.GracefulDrainController;
import com.jmqx.rule.RocksDbRuleStore;
import com.jmqx.rule.RuleDefinition;
import com.jmqx.rule.RuleEngine;
import com.jmqx.rule.sink.JdbcBatchedRuleSink;
import com.jmqx.rule.sink.KafkaBatchedRuleSink;
import com.jmqx.rule.sink.LogRuleSink;
import com.jmqx.rule.sink.RepublishRuleSink;
import com.jmqx.rule.sink.RuleSink;
import com.jmqx.rule.sink.WebhookRuleSink;
import com.jmqx.rule.sql.RuleSqlException;
import com.jmqx.rule.sql.RuleSqlParser;
import com.jmqx.session.SessionRegistry;
import com.jmqx.transport.ConnectionMetrics;

import java.util.ArrayList;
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

    private final String nodeId;
    private final String nodeRole;
    private final String nodeIp;
    private final ConnectionMetrics connectionMetrics;
    private final SessionRegistry sessionRegistry;
    private final ClusterMembershipRegistry membershipRegistry;
    private final RuleEngine ruleEngine;
    private final MqttBrokerMessageHandler brokerHandler;
    private final GracefulDrainController drainController;
    private final RocksDbRuleStore ruleStore;
    private volatile RuleReplicationGateway ruleReplicationGateway;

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
        if (!path.startsWith("/api/v2/")) {
            return false;
        }
        try {
            if ("/api/v2/status".equals(path) && "GET".equals(method)) {
                writeJson(writer, 200, buildStatusMap());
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
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("nodeId", nodeId);
        map.put("nodeRole", nodeRole);
        map.put("nodeIp", nodeIp);
        map.put("javaVersion", Runtime.version().toString());
        map.put("activeConnections", connectionMetrics == null ? 0 : connectionMetrics.getActiveConnections());
        map.put("activeSessions", sessionRegistry == null ? 0 : sessionRegistry.list().size());
        map.put("draining", drainController != null && drainController.isDraining());
        map.put("heapUsedBytes", rt.totalMemory() - rt.freeMemory());
        map.put("heapMaxBytes", rt.maxMemory());
        map.put("ruleCount", ruleEngine == null ? 0 : ruleEngine.listRules().size());
        return map;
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
                    default -> sinks.add(new LogRuleSink(sinkId));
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
