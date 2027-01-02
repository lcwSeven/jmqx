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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.List;

/**
 * Parses and validates typed configuration and telemetry payloads for Admin API v1.
 */
final class AdminApiV1RequestParser {
    private AdminApiV1RequestParser() {
    }

    static EmbeddedAdminStateStore.ClusterConfig parseClusterConfig(
        String body,
        EmbeddedAdminStateStore.ClusterConfig current
    ) {
        List<String> coreNodes = AdminApiV1JsonMapper.extractStringList(body, "coreNodes");
        List<String> replicantNodes = AdminApiV1JsonMapper.extractStringList(body, "replicantNodes");
        boolean acceptClients = AdminApiV1JsonMapper.extractBoolean(
            body, "coreAcceptClientConnections", current.coreAcceptClientConnections());
        int sharedMax = AdminApiV1JsonMapper.extractInt(
            body, "sharedSubscriptionMaxMembersPerGroup", current.sharedSubscriptionMaxMembersPerGroup());
        if (coreNodes.isEmpty()) {
            coreNodes = current.coreNodes();
        }
        return new EmbeddedAdminStateStore.ClusterConfig(coreNodes, replicantNodes, acceptClients, sharedMax);
    }

    static EmbeddedAdminStateStore.BridgeConfig parseBridgeConfig(
        String body,
        EmbeddedAdminStateStore.BridgeConfig current
    ) {
        List<String> types = AdminApiV1JsonMapper.extractStringList(body, "types");
        List<String> topicFilters = AdminApiV1JsonMapper.extractStringList(body, "topicFilters");
        boolean asyncEnabled = AdminApiV1JsonMapper.extractBoolean(body, "asyncEnabled", current.asyncEnabled());
        int asyncQueueCapacity = AdminApiV1JsonMapper.extractInt(body, "asyncQueueCapacity", current.asyncQueueCapacity());
        int asyncWorkerCount = AdminApiV1JsonMapper.extractInt(body, "asyncWorkerCount", current.asyncWorkerCount());
        if (types.isEmpty() && !AdminApiV1JsonMapper.containsField(body, "types")) {
            types = current.types();
        }
        if (topicFilters.isEmpty() && !AdminApiV1JsonMapper.containsField(body, "topicFilters")) {
            topicFilters = current.topicFilters();
        }
        EmbeddedAdminStateStore.BridgeKafkaConfig kafka = parseBridgeKafkaConfig(body, current.kafka());
        EmbeddedAdminStateStore.BridgeRocketmqConfig rocketmq = parseBridgeRocketmqConfig(body, current.rocketmq());
        EmbeddedAdminStateStore.BridgeMysqlConfig mysql = parseBridgeMysqlConfig(body, current.mysql());
        boolean enabled = AdminApiV1JsonMapper.extractBoolean(
            body, "enabled", kafka.enabled() || rocketmq.enabled() || mysql.enabled()
        );
        return new EmbeddedAdminStateStore.BridgeConfig(
            enabled, types, topicFilters, asyncEnabled, asyncQueueCapacity, asyncWorkerCount, kafka, rocketmq, mysql
        );
    }

    static EmbeddedAdminStateStore.SecurityConfig parseSecurityConfig(
        String body,
        EmbeddedAdminStateStore.SecurityConfig current
    ) {
        boolean aclEnabled = AdminApiV1JsonMapper.extractBoolean(body, "aclEnabled", current.aclEnabled());
        boolean authEnabled = AdminApiV1JsonMapper.extractBoolean(body, "authEnabled", current.authEnabled());
        List<String> aclChain = AdminApiV1JsonMapper.extractStringList(body, "aclChain");
        List<String> authChain = AdminApiV1JsonMapper.extractStringList(body, "authChain");
        long cacheTtlMs = AdminApiV1JsonMapper.extractLong(body, "cacheTtlMs", current.cacheTtlMs());
        if (aclChain.isEmpty() && !AdminApiV1JsonMapper.containsField(body, "aclChain")) {
            aclChain = current.aclChain();
        }
        if (authChain.isEmpty() && !AdminApiV1JsonMapper.containsField(body, "authChain")) {
            authChain = current.authChain();
        }
        boolean aclDefaultAllow = AdminApiV1JsonMapper.extractBoolean(body, "aclDefaultAllow", current.aclDefaultAllow());
        return new EmbeddedAdminStateStore.SecurityConfig(
            aclEnabled,
            aclChain,
            aclDefaultAllow,
            parseAclHttpConfig(body, current.aclHttp()),
            parseAclFileConfig(body, current.aclFile()),
            parseAclRedisConfig(body, current.aclRedis()),
            authEnabled,
            authChain,
            cacheTtlMs,
            parseAuthHttpConfig(body, current.authHttp()),
            parseAuthBuiltInDatabaseConfig(body, current.authBuiltInDatabase()),
            parseAuthRedisConfig(body, current.authRedis()),
            parseAuthMysqlConfig(body, current.authMysql()),
            parseAuthPostgresqlConfig(body, current.authPostgresql())
        );
    }

    static EmbeddedAdminStateStore.NodeMetrics parseNodeMetrics(
        String reportedNodeId,
        String body,
        String clusterId,
        String localNodeId,
        String localNodeRole,
        AdminStateRepository stateStore
    ) {
        String effectiveNodeId = AdminApiV1JsonMapper.normalize(reportedNodeId, localNodeId);
        String effectiveNodeIp = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "nodeIp"), "unknown");
        long inbound = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "inboundBytes", 0L));
        long outbound = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "outboundBytes", 0L));
        int connections = Math.max(0, AdminApiV1JsonMapper.extractInt(body, "connectedClients", 0));
        long reportTime = AdminApiV1JsonMapper.extractLong(body, "reportTime", System.currentTimeMillis());
        long connectAuthSuccess = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "connectAuthSuccess", 0L));
        long connectAuthFailure = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "connectAuthFailure", 0L));
        long connectAuthError = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "connectAuthError", 0L));
        long connectAuthSlow = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "connectAuthSlow", 0L));
        long connectAuthAvgMs = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "connectAuthAvgMs", 0L));
        long connectAuthMaxMs = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "connectAuthMaxMs", 0L));
        long publishAclAllow = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "publishAclAllow", 0L));
        long publishAclDeny = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "publishAclDeny", 0L));
        long publishAclError = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "publishAclError", 0L));
        long publishAclSlow = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "publishAclSlow", 0L));
        long publishAclAvgMs = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "publishAclAvgMs", 0L));
        long publishAclMaxMs = Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "publishAclMaxMs", 0L));

        String role = "";
        for (EmbeddedAdminStateStore.NodeMetrics current : stateStore.listNodeMetrics(clusterId)) {
            if (effectiveNodeId.equals(current.nodeId())) {
                role = current.role();
                break;
            }
        }
        if (effectiveNodeId.equals(localNodeId) && (role == null || role.isBlank())) {
            role = localNodeRole;
        }
        if (role == null || role.isBlank()) {
            role = "UNKNOWN";
        }
        return new EmbeddedAdminStateStore.NodeMetrics(
            effectiveNodeId, effectiveNodeIp, role, inbound, outbound, connections, reportTime,
            connectAuthSuccess, connectAuthFailure, connectAuthError, connectAuthSlow, connectAuthAvgMs, connectAuthMaxMs,
            publishAclAllow, publishAclDeny, publishAclError, publishAclSlow, publishAclAvgMs, publishAclMaxMs
        );
    }

    static EmbeddedAdminStateStore.ClientSnapshot parseClientSnapshot(String body) {
        return new EmbeddedAdminStateStore.ClientSnapshot(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "clientId"), ""),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "nodeId"), "unknown"),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "clientIp"), "unknown"),
            Math.max(0, AdminApiV1JsonMapper.extractInt(body, "keepAliveSeconds", 0)),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "connectionType"), ""),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "username"), ""),
            Math.max(0L, AdminApiV1JsonMapper.extractLong(body, "connectedAt", System.currentTimeMillis())),
            List.of()
        );
    }

    static EmbeddedAdminStateStore.BlacklistEntry parseBlacklistEntry(String body, String source) {
        String type = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "type"), "clientId");
        String value = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "value"), "");
        if (value.isBlank()) {
            return null;
        }
        return new EmbeddedAdminStateStore.BlacklistEntry(type, value, System.currentTimeMillis(), source);
    }

    static String validateSecurityConfig(EmbeddedAdminStateStore.SecurityConfig config) {
        if (config == null || !config.authEnabled() || config.authChain().isEmpty()) {
            return null;
        }
        for (String rawPlugin : config.authChain()) {
            String plugin = AdminApiV1JsonMapper.normalize(rawPlugin, "").toLowerCase();
            if ("mysql".equals(plugin)) {
                String error = validateJdbcConfig(
                    "MySQL",
                    "com.mysql.cj.jdbc.Driver",
                    config.authMysql().url(),
                    config.authMysql().user(),
                    config.authMysql().password(),
                    config.authMysql().query()
                );
                if (error != null) {
                    return error;
                }
            }
            if ("postgresql".equals(plugin)) {
                String error = validateJdbcConfig(
                    "PostgreSQL",
                    "org.postgresql.Driver",
                    config.authPostgresql().url(),
                    config.authPostgresql().user(),
                    config.authPostgresql().password(),
                    config.authPostgresql().query()
                );
                if (error != null) {
                    return error;
                }
            }
        }
        return null;
    }

    static String validateBridgeConfig(EmbeddedAdminStateStore.BridgeConfig config) {
        if (config == null || !config.enabled()) {
            return null;
        }
        if (config.types().isEmpty()) {
            return "已启用桥接时，至少需要选择一种桥接类型";
        }
        return null;
    }

    private static EmbeddedAdminStateStore.AclHttpConfig parseAclHttpConfig(
        String body,
        EmbeddedAdminStateStore.AclHttpConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "aclHttp");
        if (segment == null) {
            return current;
        }
        String template = AdminApiV1JsonMapper.extractString(segment, "bodyTemplate");
        return new EmbeddedAdminStateStore.AclHttpConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "url"), current.url()),
            AdminApiV1JsonMapper.extractInt(segment, "timeoutMs", current.timeoutMs()),
            template == null ? current.bodyTemplate() : template
        );
    }

    private static EmbeddedAdminStateStore.BridgeKafkaConfig parseBridgeKafkaConfig(
        String body,
        EmbeddedAdminStateStore.BridgeKafkaConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "kafka");
        if (segment == null) {
            return current;
        }
        List<String> filters = AdminApiV1JsonMapper.extractStringList(segment, "sourceTopicFilters");
        if (filters.isEmpty() && !AdminApiV1JsonMapper.containsField(segment, "sourceTopicFilters")) {
            filters = current.sourceTopicFilters();
        }
        return new EmbeddedAdminStateStore.BridgeKafkaConfig(
            AdminApiV1JsonMapper.extractBoolean(segment, "enabled", current.enabled()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "bootstrapServers"), current.bootstrapServers()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "topic"), current.topic()),
            filters,
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "acks"), current.acks()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "clientId"), current.clientId()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "compressionType"), current.compressionType())
        );
    }

    private static EmbeddedAdminStateStore.BridgeRocketmqConfig parseBridgeRocketmqConfig(
        String body,
        EmbeddedAdminStateStore.BridgeRocketmqConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "rocketmq");
        if (segment == null) {
            return current;
        }
        List<String> filters = AdminApiV1JsonMapper.extractStringList(segment, "sourceTopicFilters");
        if (filters.isEmpty() && !AdminApiV1JsonMapper.containsField(segment, "sourceTopicFilters")) {
            filters = current.sourceTopicFilters();
        }
        return new EmbeddedAdminStateStore.BridgeRocketmqConfig(
            AdminApiV1JsonMapper.extractBoolean(segment, "enabled", current.enabled()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "nameServer"), current.nameServer()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "producerGroup"), current.producerGroup()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "topic"), current.topic()),
            filters,
            AdminApiV1JsonMapper.extractBoolean(segment, "syncSend", current.syncSend()),
            AdminApiV1JsonMapper.extractInt(segment, "timeoutMs", current.timeoutMs())
        );
    }

    private static EmbeddedAdminStateStore.BridgeMysqlConfig parseBridgeMysqlConfig(
        String body,
        EmbeddedAdminStateStore.BridgeMysqlConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "mysql");
        if (segment == null) {
            return current;
        }
        List<String> filters = AdminApiV1JsonMapper.extractStringList(segment, "sourceTopicFilters");
        if (filters.isEmpty() && !AdminApiV1JsonMapper.containsField(segment, "sourceTopicFilters")) {
            filters = current.sourceTopicFilters();
        }
        String driver = AdminApiV1JsonMapper.extractString(segment, "driver");
        String password = AdminApiV1JsonMapper.extractString(segment, "password");
        return new EmbeddedAdminStateStore.BridgeMysqlConfig(
            AdminApiV1JsonMapper.extractBoolean(segment, "enabled", current.enabled()),
            driver == null ? current.driver() : driver,
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "url"), current.url()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "user"), current.user()),
            password == null ? current.password() : password,
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "table"), current.table()),
            filters,
            AdminApiV1JsonMapper.extractBoolean(segment, "autoCreateTable", current.autoCreateTable()),
            AdminApiV1JsonMapper.extractInt(segment, "poolMinIdle", current.poolMinIdle()),
            AdminApiV1JsonMapper.extractInt(segment, "poolMaxSize", current.poolMaxSize()),
            AdminApiV1JsonMapper.extractLong(segment, "poolConnectionTimeoutMs", current.poolConnectionTimeoutMs()),
            AdminApiV1JsonMapper.extractLong(segment, "poolIdleTimeoutMs", current.poolIdleTimeoutMs()),
            AdminApiV1JsonMapper.extractLong(segment, "poolMaxLifetimeMs", current.poolMaxLifetimeMs())
        );
    }

    private static EmbeddedAdminStateStore.AclFileConfig parseAclFileConfig(
        String body,
        EmbeddedAdminStateStore.AclFileConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "aclFile");
        if (segment == null) {
            return current;
        }
        return new EmbeddedAdminStateStore.AclFileConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "path"), current.path())
        );
    }

    private static EmbeddedAdminStateStore.AclRedisConfig parseAclRedisConfig(
        String body,
        EmbeddedAdminStateStore.AclRedisConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "aclRedis");
        if (segment == null) {
            return current;
        }
        String password = AdminApiV1JsonMapper.extractString(segment, "password");
        return new EmbeddedAdminStateStore.AclRedisConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "host"), current.host()),
            AdminApiV1JsonMapper.extractInt(segment, "port", current.port()),
            password == null ? current.password() : password,
            AdminApiV1JsonMapper.extractInt(segment, "db", current.db()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "keyPrefix"), current.keyPrefix()),
            AdminApiV1JsonMapper.extractInt(segment, "timeoutMs", current.timeoutMs())
        );
    }

    private static EmbeddedAdminStateStore.AuthHttpConfig parseAuthHttpConfig(
        String body,
        EmbeddedAdminStateStore.AuthHttpConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "authHttp");
        if (segment == null) {
            return current;
        }
        return new EmbeddedAdminStateStore.AuthHttpConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "method"), current.method()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "url"), current.url()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "headersText"), current.headersText()),
            AdminApiV1JsonMapper.extractBoolean(segment, "tlsEnabled", current.tlsEnabled()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "bodyTemplate"), current.bodyTemplate()),
            AdminApiV1JsonMapper.extractInt(segment, "poolSize", current.poolSize()),
            AdminApiV1JsonMapper.extractInt(segment, "rateLimitPerSecond", current.rateLimitPerSecond()),
            AdminApiV1JsonMapper.extractInt(
                segment, "requestTimeoutMs", AdminApiV1JsonMapper.extractInt(segment, "timeoutMs", current.requestTimeoutMs())),
            AdminApiV1JsonMapper.extractInt(segment, "connectTimeoutMs", current.connectTimeoutMs()),
            AdminApiV1JsonMapper.extractInt(segment, "pipelineCount", current.pipelineCount())
        );
    }

    private static EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig parseAuthBuiltInDatabaseConfig(
        String body,
        EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "authBuiltInDatabase");
        if (segment == null) {
            return current;
        }
        return new EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "accountType"), current.accountType()),
            AdminApiV1JsonMapper.normalize(
                AdminApiV1JsonMapper.extractString(segment, "passwordHashAlgorithm"), current.passwordHashAlgorithm()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "saltPosition"), current.saltPosition())
        );
    }

    private static EmbeddedAdminStateStore.AuthRedisConfig parseAuthRedisConfig(
        String body,
        EmbeddedAdminStateStore.AuthRedisConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "authRedis");
        if (segment == null) {
            return current;
        }
        String password = AdminApiV1JsonMapper.extractString(segment, "password");
        return new EmbeddedAdminStateStore.AuthRedisConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "host"), current.host()),
            AdminApiV1JsonMapper.extractInt(segment, "port", current.port()),
            password == null ? current.password() : password,
            AdminApiV1JsonMapper.extractInt(segment, "db", current.db()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "keyPrefix"), current.keyPrefix()),
            AdminApiV1JsonMapper.extractInt(segment, "timeoutMs", current.timeoutMs())
        );
    }

    private static EmbeddedAdminStateStore.AuthMysqlConfig parseAuthMysqlConfig(
        String body,
        EmbeddedAdminStateStore.AuthMysqlConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "authMysql");
        if (segment == null) {
            return current;
        }
        String password = AdminApiV1JsonMapper.extractString(segment, "password");
        return new EmbeddedAdminStateStore.AuthMysqlConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "url"), current.url()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "user"), current.user()),
            password == null ? current.password() : password,
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "query"), current.query()),
            AdminApiV1JsonMapper.extractInt(segment, "poolMinIdle", current.poolMinIdle()),
            AdminApiV1JsonMapper.extractInt(segment, "poolMaxSize", current.poolMaxSize()),
            AdminApiV1JsonMapper.extractLong(segment, "poolConnectionTimeoutMs", current.poolConnectionTimeoutMs()),
            AdminApiV1JsonMapper.extractLong(segment, "poolIdleTimeoutMs", current.poolIdleTimeoutMs()),
            AdminApiV1JsonMapper.extractLong(segment, "poolMaxLifetimeMs", current.poolMaxLifetimeMs())
        );
    }

    private static EmbeddedAdminStateStore.AuthPostgresqlConfig parseAuthPostgresqlConfig(
        String body,
        EmbeddedAdminStateStore.AuthPostgresqlConfig current
    ) {
        String segment = AdminApiV1JsonMapper.extractObject(body, "authPostgresql");
        if (segment == null) {
            return current;
        }
        String password = AdminApiV1JsonMapper.extractString(segment, "password");
        return new EmbeddedAdminStateStore.AuthPostgresqlConfig(
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "url"), current.url()),
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "user"), current.user()),
            password == null ? current.password() : password,
            AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(segment, "query"), current.query()),
            AdminApiV1JsonMapper.extractInt(segment, "poolMinIdle", current.poolMinIdle()),
            AdminApiV1JsonMapper.extractInt(segment, "poolMaxSize", current.poolMaxSize()),
            AdminApiV1JsonMapper.extractLong(segment, "poolConnectionTimeoutMs", current.poolConnectionTimeoutMs()),
            AdminApiV1JsonMapper.extractLong(segment, "poolIdleTimeoutMs", current.poolIdleTimeoutMs()),
            AdminApiV1JsonMapper.extractLong(segment, "poolMaxLifetimeMs", current.poolMaxLifetimeMs())
        );
    }

    private static String validateJdbcConfig(
        String databaseType,
        String driverClassName,
        String url,
        String user,
        String password,
        String query
    ) {
        try {
            Class.forName(driverClassName);
        } catch (ClassNotFoundException exception) {
            return databaseType + " 驱动未找到";
        }
        try (Connection connection = DriverManager.getConnection(url, user, password);
             PreparedStatement ignored = connection.prepareStatement(query)) {
            return null;
        } catch (Exception exception) {
            return databaseType + " 连接验证失败: "
                + AdminApiV1JsonMapper.normalize(exception.getMessage(), exception.getClass().getSimpleName());
        }
    }
}
