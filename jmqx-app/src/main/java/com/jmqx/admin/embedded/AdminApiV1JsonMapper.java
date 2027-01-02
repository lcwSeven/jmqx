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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure JSON serialization, field extraction, and query-string helpers for Admin API v1.
 */
final class AdminApiV1JsonMapper {
    private static final ObjectMapper JSON = new ObjectMapper();

    private AdminApiV1JsonMapper() {
    }

    static String toClientRowJson(EmbeddedAdminStateStore.ClientSnapshot snapshot) {
        return "{"
            + "\"clientId\":\"" + escape(snapshot == null ? "" : snapshot.clientId()) + "\","
            + "\"nodeId\":\"" + escape(snapshot == null ? "" : snapshot.nodeId()) + "\","
            + "\"clientIp\":\"" + escape(snapshot == null ? "" : snapshot.clientIp()) + "\","
            + "\"keepAliveSeconds\":" + (snapshot == null ? 0 : snapshot.keepAliveSeconds()) + ","
            + "\"connectionType\":\"" + escape(snapshot == null ? "" : snapshot.connectionType()) + "\","
            + "\"username\":\"" + escape(snapshot == null ? "" : snapshot.username()) + "\","
            + "\"connectedAt\":" + (snapshot == null ? 0L : snapshot.connectedAt())
            + "}";
    }

    static String toClustersJson(List<EmbeddedAdminStateStore.ClusterSummary> clusters) {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < clusters.size(); i++) {
            if (i > 0) {
                builder.append(",");
            }
            builder.append(toClusterJson(clusters.get(i)));
        }
        builder.append("]");
        return builder.toString();
    }

    static String toClusterJson(EmbeddedAdminStateStore.ClusterSummary cluster) {
        return "{"
            + "\"clusterId\":\"" + escape(cluster.clusterId()) + "\","
            + "\"displayName\":\"" + escape(cluster.displayName()) + "\","
            + "\"seedCoreNode\":\"" + escape(cluster.seedCoreNode()) + "\","
            + "\"createdAt\":" + cluster.createdAt()
            + "}";
    }

    static String toClusterConfigJson(EmbeddedAdminStateStore.ClusterConfig config) {
        return "{"
            + "\"coreNodes\":" + toStringArray(config.coreNodes()) + ","
            + "\"replicantNodes\":" + toStringArray(config.replicantNodes()) + ","
            + "\"coreAcceptClientConnections\":" + config.coreAcceptClientConnections() + ","
            + "\"sharedSubscriptionMaxMembersPerGroup\":" + config.sharedSubscriptionMaxMembersPerGroup()
            + "}";
    }

    static String toSecurityConfigJson(EmbeddedAdminStateStore.SecurityConfig config) {
        return "{"
            + "\"aclEnabled\":" + config.aclEnabled() + ","
            + "\"aclChain\":" + toStringArray(config.aclChain()) + ","
            + "\"aclDefaultAllow\":" + config.aclDefaultAllow() + ","
            + "\"aclHttp\":" + toAclHttpJson(config.aclHttp()) + ","
            + "\"aclFile\":" + toAclFileJson(config.aclFile()) + ","
            + "\"aclRedis\":" + toAclRedisJson(config.aclRedis()) + ","
            + "\"authEnabled\":" + config.authEnabled() + ","
            + "\"authChain\":" + toStringArray(config.authChain()) + ","
            + "\"cacheTtlMs\":" + config.cacheTtlMs() + ","
            + "\"authHttp\":" + toAuthHttpJson(config.authHttp()) + ","
            + "\"authBuiltInDatabase\":" + toAuthBuiltInDatabaseJson(config.authBuiltInDatabase()) + ","
            + "\"authRedis\":" + toAuthRedisJson(config.authRedis()) + ","
            + "\"authMysql\":" + toAuthMysqlJson(config.authMysql()) + ","
            + "\"authPostgresql\":" + toAuthPostgresqlJson(config.authPostgresql())
            + "}";
    }

    static String toBridgeConfigJson(EmbeddedAdminStateStore.BridgeConfig config) {
        return "{"
            + "\"enabled\":" + config.enabled() + ","
            + "\"types\":" + toStringArray(config.types()) + ","
            + "\"topicFilters\":" + toStringArray(config.topicFilters()) + ","
            + "\"asyncEnabled\":" + config.asyncEnabled() + ","
            + "\"asyncQueueCapacity\":" + config.asyncQueueCapacity() + ","
            + "\"asyncWorkerCount\":" + config.asyncWorkerCount() + ","
            + "\"kafka\":" + toBridgeKafkaJson(config.kafka()) + ","
            + "\"rocketmq\":" + toBridgeRocketmqJson(config.rocketmq()) + ","
            + "\"mysql\":" + toBridgeMysqlJson(config.mysql())
            + "}";
    }

    static String toBridgeKafkaJson(EmbeddedAdminStateStore.BridgeKafkaConfig config) {
        return "{"
            + "\"enabled\":" + config.enabled() + ","
            + "\"bootstrapServers\":\"" + escape(config.bootstrapServers()) + "\","
            + "\"topic\":\"" + escape(config.topic()) + "\","
            + "\"sourceTopicFilters\":" + toStringArray(config.sourceTopicFilters()) + ","
            + "\"acks\":\"" + escape(config.acks()) + "\","
            + "\"clientId\":\"" + escape(config.clientId()) + "\","
            + "\"compressionType\":\"" + escape(config.compressionType()) + "\""
            + "}";
    }

    static String toBridgeRocketmqJson(EmbeddedAdminStateStore.BridgeRocketmqConfig config) {
        return "{"
            + "\"enabled\":" + config.enabled() + ","
            + "\"nameServer\":\"" + escape(config.nameServer()) + "\","
            + "\"producerGroup\":\"" + escape(config.producerGroup()) + "\","
            + "\"topic\":\"" + escape(config.topic()) + "\","
            + "\"sourceTopicFilters\":" + toStringArray(config.sourceTopicFilters()) + ","
            + "\"syncSend\":" + config.syncSend() + ","
            + "\"timeoutMs\":" + config.timeoutMs()
            + "}";
    }

    static String toBridgeMysqlJson(EmbeddedAdminStateStore.BridgeMysqlConfig config) {
        return "{"
            + "\"enabled\":" + config.enabled() + ","
            + "\"driver\":\"" + escape(config.driver()) + "\","
            + "\"url\":\"" + escape(config.url()) + "\","
            + "\"user\":\"" + escape(config.user()) + "\","
            + "\"password\":\"" + escape(config.password()) + "\","
            + "\"table\":\"" + escape(config.table()) + "\","
            + "\"sourceTopicFilters\":" + toStringArray(config.sourceTopicFilters()) + ","
            + "\"autoCreateTable\":" + config.autoCreateTable() + ","
            + "\"poolMinIdle\":" + config.poolMinIdle() + ","
            + "\"poolMaxSize\":" + config.poolMaxSize() + ","
            + "\"poolConnectionTimeoutMs\":" + config.poolConnectionTimeoutMs() + ","
            + "\"poolIdleTimeoutMs\":" + config.poolIdleTimeoutMs() + ","
            + "\"poolMaxLifetimeMs\":" + config.poolMaxLifetimeMs()
            + "}";
    }

    static String toAclHttpJson(EmbeddedAdminStateStore.AclHttpConfig config) {
        return "{"
            + "\"url\":\"" + escape(config.url()) + "\","
            + "\"timeoutMs\":" + config.timeoutMs() + ","
            + "\"bodyTemplate\":\"" + escape(config.bodyTemplate()) + "\""
            + "}";
    }

    static String toAclFileJson(EmbeddedAdminStateStore.AclFileConfig config) {
        return "{"
            + "\"path\":\"" + escape(config.path()) + "\""
            + "}";
    }

    static String toAclRedisJson(EmbeddedAdminStateStore.AclRedisConfig config) {
        return "{"
            + "\"host\":\"" + escape(config.host()) + "\","
            + "\"port\":" + config.port() + ","
            + "\"password\":\"" + escape(config.password()) + "\","
            + "\"db\":" + config.db() + ","
            + "\"keyPrefix\":\"" + escape(config.keyPrefix()) + "\","
            + "\"timeoutMs\":" + config.timeoutMs()
            + "}";
    }

    static String toAuthHttpJson(EmbeddedAdminStateStore.AuthHttpConfig config) {
        return "{"
            + "\"method\":\"" + escape(config.method()) + "\","
            + "\"url\":\"" + escape(config.url()) + "\","
            + "\"headersText\":\"" + escape(config.headersText()) + "\","
            + "\"tlsEnabled\":" + config.tlsEnabled() + ","
            + "\"bodyTemplate\":\"" + escape(config.bodyTemplate()) + "\","
            + "\"poolSize\":" + config.poolSize() + ","
            + "\"rateLimitPerSecond\":" + config.rateLimitPerSecond() + ","
            + "\"requestTimeoutMs\":" + config.requestTimeoutMs() + ","
            + "\"connectTimeoutMs\":" + config.connectTimeoutMs() + ","
            + "\"pipelineCount\":" + config.pipelineCount()
            + "}";
    }

    static String toAuthBuiltInDatabaseJson(EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config) {
        return "{"
            + "\"accountType\":\"" + escape(config.accountType()) + "\","
            + "\"passwordHashAlgorithm\":\"" + escape(config.passwordHashAlgorithm()) + "\","
            + "\"saltPosition\":\"" + escape(config.saltPosition()) + "\""
            + "}";
    }

    static String toAuthRedisJson(EmbeddedAdminStateStore.AuthRedisConfig config) {
        return "{"
            + "\"host\":\"" + escape(config.host()) + "\","
            + "\"port\":" + config.port() + ","
            + "\"password\":\"" + escape(config.password()) + "\","
            + "\"db\":" + config.db() + ","
            + "\"keyPrefix\":\"" + escape(config.keyPrefix()) + "\","
            + "\"timeoutMs\":" + config.timeoutMs()
            + "}";
    }

    static String toAuthMysqlJson(EmbeddedAdminStateStore.AuthMysqlConfig config) {
        return "{"
            + "\"url\":\"" + escape(config.url()) + "\","
            + "\"user\":\"" + escape(config.user()) + "\","
            + "\"password\":\"" + escape(config.password()) + "\","
            + "\"query\":\"" + escape(config.query()) + "\","
            + "\"poolMinIdle\":" + config.poolMinIdle() + ","
            + "\"poolMaxSize\":" + config.poolMaxSize() + ","
            + "\"poolConnectionTimeoutMs\":" + config.poolConnectionTimeoutMs() + ","
            + "\"poolIdleTimeoutMs\":" + config.poolIdleTimeoutMs() + ","
            + "\"poolMaxLifetimeMs\":" + config.poolMaxLifetimeMs()
            + "}";
    }

    static String toAuthPostgresqlJson(EmbeddedAdminStateStore.AuthPostgresqlConfig config) {
        return "{"
            + "\"url\":\"" + escape(config.url()) + "\","
            + "\"user\":\"" + escape(config.user()) + "\","
            + "\"password\":\"" + escape(config.password()) + "\","
            + "\"query\":\"" + escape(config.query()) + "\","
            + "\"poolMinIdle\":" + config.poolMinIdle() + ","
            + "\"poolMaxSize\":" + config.poolMaxSize() + ","
            + "\"poolConnectionTimeoutMs\":" + config.poolConnectionTimeoutMs() + ","
            + "\"poolIdleTimeoutMs\":" + config.poolIdleTimeoutMs() + ","
            + "\"poolMaxLifetimeMs\":" + config.poolMaxLifetimeMs()
            + "}";
    }

    static String toFullConfigJson(EmbeddedAdminStateStore.ClusterFullConfig config) {
        return "{"
            + "\"summary\":" + toClusterJson(config.summary()) + ","
            + "\"clusterConfig\":" + toClusterConfigJson(config.clusterConfig()) + ","
            + "\"securityConfig\":" + toSecurityConfigJson(config.securityConfig())
            + "}";
    }

    static String toNodeMetricsJson(EmbeddedAdminStateStore.NodeMetrics metrics) {
        return "{"
            + "\"nodeId\":\"" + escape(metrics.nodeId()) + "\","
            + "\"nodeIp\":\"" + escape(metrics.nodeIp()) + "\","
            + "\"role\":\"" + escape(metrics.role()) + "\","
            + "\"inboundBytes\":" + metrics.inboundBytes() + ","
            + "\"outboundBytes\":" + metrics.outboundBytes() + ","
            + "\"connectedClients\":" + metrics.connectedClients() + ","
            + "\"connectAuthSuccess\":" + metrics.connectAuthSuccess() + ","
            + "\"connectAuthFailure\":" + metrics.connectAuthFailure() + ","
            + "\"connectAuthError\":" + metrics.connectAuthError() + ","
            + "\"connectAuthSlow\":" + metrics.connectAuthSlow() + ","
            + "\"connectAuthAvgMs\":" + metrics.connectAuthAvgMs() + ","
            + "\"connectAuthMaxMs\":" + metrics.connectAuthMaxMs() + ","
            + "\"publishAclAllow\":" + metrics.publishAclAllow() + ","
            + "\"publishAclDeny\":" + metrics.publishAclDeny() + ","
            + "\"publishAclError\":" + metrics.publishAclError() + ","
            + "\"publishAclSlow\":" + metrics.publishAclSlow() + ","
            + "\"publishAclAvgMs\":" + metrics.publishAclAvgMs() + ","
            + "\"publishAclMaxMs\":" + metrics.publishAclMaxMs() + ","
            + "\"lastReportTime\":" + metrics.reportTime()
            + "}";
    }

    static String toAuditLogJson(EmbeddedAdminStateStore.AuditLogEntry entry) {
        return "{"
            + "\"id\":\"" + escape(entry.id()) + "\","
            + "\"clusterId\":\"" + escape(entry.clusterId()) + "\","
            + "\"action\":\"" + escape(entry.action()) + "\","
            + "\"source\":\"" + escape(entry.source()) + "\","
            + "\"timestamp\":" + entry.timestamp() + ","
            + "\"beforeJson\":\"" + escape(entry.beforeJson()) + "\","
            + "\"afterJson\":\"" + escape(entry.afterJson()) + "\""
            + "}";
    }

    static String toAuditLogsJson(List<EmbeddedAdminStateStore.AuditLogEntry> entries) {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                builder.append(",");
            }
            builder.append(toAuditLogJson(entries.get(i)));
        }
        builder.append("]");
        return builder.toString();
    }

    static String toBlacklistEntryJson(EmbeddedAdminStateStore.BlacklistEntry entry) {
        return "{"
            + "\"type\":\"" + escape(entry.type()) + "\","
            + "\"value\":\"" + escape(entry.value()) + "\","
            + "\"createdAt\":" + entry.createdAt() + ","
            + "\"source\":\"" + escape(entry.source()) + "\""
            + "}";
    }

    static String toAdminAuditJson(AdminAuthRuntime.Config config) {
        if (config == null) {
            return "{}";
        }
        return "{"
            + "\"username\":\"" + escape(config.username()) + "\","
            + "\"role\":\"" + escape(config.role()) + "\""
            + "}";
    }

    static String toStringArray(List<String> values) {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                builder.append(",");
            }
            builder.append("\"").append(escape(values.get(i))).append("\"");
        }
        builder.append("]");
        return builder.toString();
    }

    static Map<String, String> parseQuery(String raw) {
        Map<String, String> query = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return query;
        }
        String[] pairs = raw.split("&");
        for (String pair : pairs) {
            int idx = pair.indexOf('=');
            if (idx < 0) {
                query.put(decode(pair), "");
                continue;
            }
            query.put(decode(pair.substring(0, idx)), decode(pair.substring(idx + 1)));
        }
        return query;
    }

    static String decode(String value) {
        return URLDecoder.decode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    static int parseInt(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (Exception ignored) {
            return defaultValue;
        }
    }

    static boolean containsIgnoreCase(String source, String target) {
        if (target == null || target.isBlank()) {
            return true;
        }
        if (source == null) {
            return false;
        }
        return source.toLowerCase().contains(target.toLowerCase());
    }

    static String normalize(String value, String defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return value.trim();
    }

    /**
     * Parses JSON once per lookup; looks up the key at the top level first and otherwise depth-first
     * so escaped characters, nested objects, and commas inside strings are preserved intact.
     */
    static JsonNode parseJson(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(body);
        } catch (Exception malformed) {
            return null;
        }
    }

    static JsonNode findField(JsonNode node, String key) {
        if (node == null || key == null) {
            return null;
        }
        JsonNode direct = node.get(key);
        if (direct != null) {
            return direct;
        }
        if (node.isContainerNode()) {
            for (JsonNode child : node) {
                JsonNode found = findField(child, key);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static String extractString(String body, String key) {
        JsonNode node = findField(parseJson(body), key);
        if (node == null || node.isNull() || node.isContainerNode()) {
            return null;
        }
        return node.asText();
    }

    static List<String> extractStringList(String body, String key) {
        JsonNode node = findField(parseJson(body), key);
        List<String> result = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                String value = item == null || item.isNull() || item.isContainerNode() ? null : item.asText();
                if (value != null && !value.isBlank()) {
                    result.add(value);
                }
            }
        }
        return result;
    }

    static boolean extractBoolean(String body, String key, boolean defaultValue) {
        JsonNode node = findField(parseJson(body), key);
        if (node == null || node.isNull() || node.isContainerNode()) {
            return defaultValue;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isNumber()) {
            return node.asLong() != 0L;
        }
        return "true".equalsIgnoreCase(node.asText().trim());
    }

    static int extractInt(String body, String key, int defaultValue) {
        long value = extractLong(body, key, Long.MIN_VALUE);
        if (value == Long.MIN_VALUE || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            return defaultValue;
        }
        return (int) value;
    }

    static long extractLong(String body, String key, long defaultValue) {
        JsonNode node = findField(parseJson(body), key);
        if (node == null || node.isNull() || node.isContainerNode()) {
            return defaultValue;
        }
        if (node.isNumber()) {
            return node.longValue();
        }
        try {
            return Long.parseLong(node.asText().trim());
        } catch (Exception notANumber) {
            return defaultValue;
        }
    }

    static boolean containsField(String body, String key) {
        return findField(parseJson(body), key) != null;
    }

    static String extractObject(String body, String key) {
        JsonNode node = findField(parseJson(body), key);
        return node != null && node.isObject() ? node.toString() : null;
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value
            .replace("\\", "\\\\")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\t", "\\t")
            .replace("\"", "\\\"");
    }
}
