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

import com.jmqx.broker.core.SecurityPipelineMetrics;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.transport.ConnectionMetrics;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * Handles all authenticated Admin API v1 routes, cluster/client snapshot views,
 * configuration updates, blacklist management, built-in user operations, and audit logs.
 */
final class AdminApiV1Handler {
    private final AdminAuthRuntime adminAuthRuntime;
    private final AdminConsoleAuth consoleAuth;
    private final String defaultClusterId;
    private final String nodeId;
    private final String nodeIp;
    private final String nodeRole;
    private final SessionRegistry sessionRegistry;
    private final SubscriptionRegistry subscriptionRegistry;
    private final ConnectionMetrics connectionMetrics;
    private final Supplier<SecurityPipelineMetrics.Snapshot> securityMetricsSupplier;
    private final AdminStateRepository stateStore;
    private final BuiltInDatabaseUserService builtInDatabaseUserService;
    private final AdminPanelServer.SecurityConfigUpdater securityConfigUpdater;
    private final AdminPanelServer.ClusterConfigUpdater clusterConfigUpdater;
    private final AdminPanelServer.BridgeConfigUpdater bridgeConfigUpdater;
    private final AdminPanelServer.ClientKickUpdater clientKickUpdater;
    private final AdminPanelServer.BlacklistUpdater blacklistUpdater;
    private final AdminPanelServer.BuiltInDatabaseUsersUpdater builtInDatabaseUsersUpdater;

    AdminApiV1Handler(
        AdminAuthRuntime adminAuthRuntime,
        AdminConsoleAuth consoleAuth,
        String defaultClusterId,
        String nodeId,
        String nodeIp,
        String nodeRole,
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        ConnectionMetrics connectionMetrics,
        Supplier<SecurityPipelineMetrics.Snapshot> securityMetricsSupplier,
        AdminStateRepository stateStore,
        BuiltInDatabaseUserService builtInDatabaseUserService,
        AdminPanelServer.SecurityConfigUpdater securityConfigUpdater,
        AdminPanelServer.ClusterConfigUpdater clusterConfigUpdater,
        AdminPanelServer.BridgeConfigUpdater bridgeConfigUpdater,
        AdminPanelServer.ClientKickUpdater clientKickUpdater,
        AdminPanelServer.BlacklistUpdater blacklistUpdater,
        AdminPanelServer.BuiltInDatabaseUsersUpdater builtInDatabaseUsersUpdater
    ) {
        this.adminAuthRuntime = adminAuthRuntime;
        this.consoleAuth = consoleAuth;
        this.defaultClusterId = defaultClusterId;
        this.nodeId = nodeId;
        this.nodeIp = nodeIp;
        this.nodeRole = nodeRole;
        this.sessionRegistry = sessionRegistry;
        this.subscriptionRegistry = subscriptionRegistry;
        this.connectionMetrics = connectionMetrics;
        this.securityMetricsSupplier = securityMetricsSupplier;
        this.stateStore = stateStore;
        this.builtInDatabaseUserService = builtInDatabaseUserService;
        this.securityConfigUpdater = securityConfigUpdater;
        this.clusterConfigUpdater = clusterConfigUpdater;
        this.bridgeConfigUpdater = bridgeConfigUpdater;
        this.clientKickUpdater = clientKickUpdater;
        this.blacklistUpdater = blacklistUpdater;
        this.builtInDatabaseUsersUpdater = builtInDatabaseUsersUpdater;
    }

    void handle(
        HttpExchange exchange,
        String method,
        String path,
        Map<String, String> query,
        String clusterId,
        String body,
        String clientKey,
        AdminPrincipal adminPrincipal
    ) throws IOException {
        if ("/api/v1/admin/logout".equals(path) && "POST".equals(method)) {
            if (adminPrincipal.sessionToken() != null) {
                consoleAuth.revokeSession(adminPrincipal.sessionToken());
                appendAuditLog(clusterId, "admin.logout", resolveAdminSource(exchange, adminPrincipal), null, null);
            }
            AdminPanelServer.writeJson(exchange, 200, "{\"success\":true}");
            return;
        }
        if ("/api/v1/admin/session".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200, toAdminSessionJson(adminPrincipal));
            return;
        }
        if ("/api/v1/admin/password".equals(path) && "PUT".equals(method)) {
            handlePasswordUpdate(exchange, clusterId, body, clientKey, adminPrincipal);
            return;
        }
        if ("/api/v1/clusters".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200, AdminApiV1JsonMapper.toClustersJson(stateStore.listClusters()));
            return;
        }
        if ("/api/v1/clusters".equals(path) && "POST".equals(method)) {
            String newClusterId = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "clusterId"), null);
            String displayName = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "displayName"), null);
            String seedCoreNode = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "seedCoreNode"), null);
            if (newClusterId == null || displayName == null || seedCoreNode == null) {
                AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"invalid create cluster request\"}");
                return;
            }
            EmbeddedAdminStateStore.ClusterSummary created = stateStore.createCluster(newClusterId, displayName, seedCoreNode);
            AdminPanelServer.writeJson(exchange, 200, AdminApiV1JsonMapper.toClusterJson(created));
            return;
        }
        if ("/api/v1/cluster/overview".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200, buildOverviewJson(clusterId));
            return;
        }
        if (handleInternalRoutes(exchange, method, path, clusterId, body)) {
            return;
        }
        if (handleConfigRoutes(exchange, method, path, query, clusterId, body)) {
            return;
        }
        if (handleBlacklistRoutes(exchange, method, path, clusterId, body, adminPrincipal)) {
            return;
        }
        if (handleBuiltInUserRoutes(exchange, method, path, clusterId, body)) {
            return;
        }
        if (handleClientRoutes(exchange, method, path, query, clusterId, adminPrincipal)) {
            return;
        }
        AdminPanelServer.writeJson(exchange, 404, "{\"error\":\"not found\"}");
    }

    private void handlePasswordUpdate(
        HttpExchange exchange,
        String clusterId,
        String body,
        String clientKey,
        AdminPrincipal adminPrincipal
    ) throws IOException {
        long retryAfter = consoleAuth.retryAfterSeconds(clientKey);
        if (retryAfter > 0L) {
            exchange.getResponseHeaders().set("Retry-After", String.valueOf(retryAfter));
            AdminPanelServer.writeJson(exchange, 429, AdminConsoleAuth.lockedOut(retryAfter).json());
            return;
        }
        String currentPassword = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "currentPassword"), "");
        String newPassword = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "newPassword"), "");
        String confirmPassword = AdminApiV1JsonMapper.normalize(
            AdminApiV1JsonMapper.extractString(body, "confirmPassword"), newPassword);
        if (!consoleAuth.verifyCurrentPassword(adminPrincipal.username(), currentPassword, clientKey)) {
            AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"当前密码不正确\"}");
            return;
        }
        if (newPassword.length() < 4) {
            AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"新密码长度至少为 4 位\"}");
            return;
        }
        if (!newPassword.equals(confirmPassword)) {
            AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"两次输入的新密码不一致\"}");
            return;
        }
        AdminAuthRuntime.Config before = adminAuthRuntime.current();
        AdminAuthRuntime.Config updated = new AdminAuthRuntime.Config(before.username(), newPassword, before.role()).normalize();
        adminAuthRuntime.update(updated);
        stateStore.setAdminAuthConfig(updated);
        // Tokens were issued for the old password: every console session must log in again.
        consoleAuth.revokeAllSessions();
        appendAuditLog(
            clusterId,
            "admin.password.updated",
            resolveAdminSource(exchange, adminPrincipal),
            AdminApiV1JsonMapper.toAdminAuditJson(before),
            AdminApiV1JsonMapper.toAdminAuditJson(updated)
        );
        AdminPanelServer.writeJson(exchange, 200, "{\"success\":true}");
    }

    private boolean handleInternalRoutes(
        HttpExchange exchange,
        String method,
        String path,
        String clusterId,
        String body
    ) throws IOException {
        if (path.startsWith("/api/v1/internal/nodes/") && path.endsWith("/metrics") && "POST".equals(method)) {
            String reportedNodeId = AdminApiV1JsonMapper.decode(
                path.substring("/api/v1/internal/nodes/".length(), path.length() - "/metrics".length()));
            EmbeddedAdminStateStore.NodeMetrics metrics = AdminApiV1RequestParser.parseNodeMetrics(
                reportedNodeId, body, clusterId, nodeId, nodeRole, stateStore);
            stateStore.upsertNodeMetrics(clusterId, metrics);
            AdminPanelServer.writeJson(exchange, 200, "{\"ok\":true}");
            return true;
        }
        if ("/api/v1/internal/clients".equals(path) && "POST".equals(method)) {
            stateStore.upsertClientSnapshot(clusterId, AdminApiV1RequestParser.parseClientSnapshot(body));
            AdminPanelServer.writeJson(exchange, 200, "{\"ok\":true}");
            return true;
        }
        if (path.startsWith("/api/v1/internal/clients/") && path.endsWith("/subscriptions") && "POST".equals(method)) {
            String clientId = AdminApiV1JsonMapper.decode(
                path.substring("/api/v1/internal/clients/".length(), path.length() - "/subscriptions".length()));
            stateStore.replaceClientSubscriptions(clusterId, clientId, AdminApiV1JsonMapper.extractStringList(body, "topics"));
            AdminPanelServer.writeJson(exchange, 200, "{\"ok\":true}");
            return true;
        }
        if (path.startsWith("/api/v1/internal/clients/") && "DELETE".equals(method)) {
            String clientId = AdminApiV1JsonMapper.decode(path.substring("/api/v1/internal/clients/".length()));
            stateStore.removeClientSnapshot(clusterId, clientId);
            AdminPanelServer.writeJson(exchange, 200, "{\"ok\":true}");
            return true;
        }
        return false;
    }

    private boolean handleConfigRoutes(
        HttpExchange exchange,
        String method,
        String path,
        Map<String, String> query,
        String clusterId,
        String body
    ) throws IOException {
        if ("/api/v1/cluster/config".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200,
                AdminApiV1JsonMapper.toClusterConfigJson(stateStore.getClusterConfig(clusterId)));
            return true;
        }
        if ("/api/v1/cluster/config".equals(path) && "PUT".equals(method)) {
            EmbeddedAdminStateStore.ClusterConfig before = stateStore.getClusterConfig(clusterId);
            EmbeddedAdminStateStore.ClusterConfig config = AdminApiV1RequestParser.parseClusterConfig(body, before);
            clusterConfigUpdater.apply(clusterId, config);
            stateStore.setClusterConfig(clusterId, config);
            appendAuditLog(
                clusterId,
                "cluster.config.updated",
                resolveAuditSource(exchange),
                AdminApiV1JsonMapper.toClusterConfigJson(before),
                AdminApiV1JsonMapper.toClusterConfigJson(config)
            );
            AdminPanelServer.writeJson(exchange, 200, AdminApiV1JsonMapper.toClusterConfigJson(config));
            return true;
        }
        if ("/api/v1/cluster/full-config".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200,
                AdminApiV1JsonMapper.toFullConfigJson(stateStore.getFullConfig(clusterId)));
            return true;
        }
        if ("/api/v1/bridge/config".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200,
                AdminApiV1JsonMapper.toBridgeConfigJson(stateStore.getBridgeConfig(clusterId)));
            return true;
        }
        if ("/api/v1/bridge/config".equals(path) && "PUT".equals(method)) {
            EmbeddedAdminStateStore.BridgeConfig before = stateStore.getBridgeConfig(clusterId);
            EmbeddedAdminStateStore.BridgeConfig config = AdminApiV1RequestParser.parseBridgeConfig(body, before);
            String validationError = AdminApiV1RequestParser.validateBridgeConfig(config);
            if (validationError != null) {
                AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"" + AdminApiV1JsonMapper.escape(validationError) + "\"}");
                return true;
            }
            bridgeConfigUpdater.apply(clusterId, config);
            stateStore.setBridgeConfig(clusterId, config);
            appendAuditLog(
                clusterId,
                "bridge.config.updated",
                resolveAuditSource(exchange),
                AdminApiV1JsonMapper.toBridgeConfigJson(before),
                AdminApiV1JsonMapper.toBridgeConfigJson(config)
            );
            AdminPanelServer.writeJson(exchange, 200, AdminApiV1JsonMapper.toBridgeConfigJson(config));
            return true;
        }
        if ("/api/v1/audit/logs".equals(path) && "GET".equals(method)) {
            int limit = Math.min(Math.max(AdminApiV1JsonMapper.parseInt(query.get("limit"), 20), 1), 200);
            AdminPanelServer.writeJson(exchange, 200,
                AdminApiV1JsonMapper.toAuditLogsJson(stateStore.listAuditLogs(clusterId, limit)));
            return true;
        }
        if ("/api/v1/security/config".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200,
                AdminApiV1JsonMapper.toSecurityConfigJson(stateStore.getSecurityConfig(clusterId)));
            return true;
        }
        if ("/api/v1/security/config".equals(path) && "PUT".equals(method)) {
            EmbeddedAdminStateStore.SecurityConfig before = stateStore.getSecurityConfig(clusterId);
            EmbeddedAdminStateStore.SecurityConfig config = AdminApiV1RequestParser.parseSecurityConfig(body, before);
            String validationError = AdminApiV1RequestParser.validateSecurityConfig(config);
            if (validationError != null) {
                AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"" + AdminApiV1JsonMapper.escape(validationError) + "\"}");
                return true;
            }
            securityConfigUpdater.apply(clusterId, config);
            stateStore.setSecurityConfig(clusterId, config);
            appendAuditLog(
                clusterId,
                "security.config.updated",
                resolveAuditSource(exchange),
                AdminApiV1JsonMapper.toSecurityConfigJson(before),
                AdminApiV1JsonMapper.toSecurityConfigJson(config)
            );
            AdminPanelServer.writeJson(exchange, 200, AdminApiV1JsonMapper.toSecurityConfigJson(config));
            return true;
        }
        return false;
    }

    private boolean handleBlacklistRoutes(
        HttpExchange exchange,
        String method,
        String path,
        String clusterId,
        String body,
        AdminPrincipal adminPrincipal
    ) throws IOException {
        if ("/api/v1/blacklist".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200, buildBlacklistJson(clusterId));
            return true;
        }
        if ("/api/v1/blacklist".equals(path) && "POST".equals(method)) {
            EmbeddedAdminStateStore.BlacklistEntry entry =
                AdminApiV1RequestParser.parseBlacklistEntry(body, resolveAdminSource(exchange, adminPrincipal));
            if (entry == null || entry.value().isBlank()) {
                AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"invalid blacklist entry\"}");
                return true;
            }
            blacklistUpdater.upsert(clusterId, entry);
            stateStore.upsertBlacklistEntry(clusterId, entry);
            appendAuditLog(
                clusterId,
                "security.blacklist.upserted",
                resolveAdminSource(exchange, adminPrincipal),
                "{}",
                AdminApiV1JsonMapper.toBlacklistEntryJson(entry)
            );
            AdminPanelServer.writeJson(exchange, 200, buildBlacklistJson(clusterId));
            return true;
        }
        if (path.startsWith("/api/v1/blacklist/") && "DELETE".equals(method)) {
            String suffix = AdminApiV1JsonMapper.decode(path.substring("/api/v1/blacklist/".length()));
            int split = suffix.indexOf('/');
            if (split <= 0) {
                AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"invalid blacklist path\"}");
                return true;
            }
            String type = suffix.substring(0, split);
            String value = suffix.substring(split + 1);
            blacklistUpdater.delete(clusterId, type, value);
            stateStore.removeBlacklistEntry(clusterId, type, value);
            appendAuditLog(
                clusterId,
                "security.blacklist.deleted",
                resolveAdminSource(exchange, adminPrincipal),
                "{\"type\":\"" + AdminApiV1JsonMapper.escape(type)
                    + "\",\"value\":\"" + AdminApiV1JsonMapper.escape(value) + "\"}",
                "{}"
            );
            AdminPanelServer.writeJson(exchange, 200, buildBlacklistJson(clusterId));
            return true;
        }
        return false;
    }

    private boolean handleBuiltInUserRoutes(
        HttpExchange exchange,
        String method,
        String path,
        String clusterId,
        String body
    ) throws IOException {
        if ("/api/v1/auth/built-in/users".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200, buildBuiltInUsersJson(clusterId));
            return true;
        }
        if ("/api/v1/auth/built-in/users".equals(path) && "DELETE".equals(method)) {
            builtInDatabaseUsersUpdater.deleteAll(clusterId);
            AdminPanelServer.writeJson(exchange, 200, buildBuiltInUsersJson(clusterId));
            return true;
        }
        if ("/api/v1/auth/built-in/users".equals(path) && "POST".equals(method)) {
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config =
                stateStore.getSecurityConfig(clusterId).authBuiltInDatabase();
            String userId = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "userId"), "");
            String password = AdminApiV1JsonMapper.normalize(AdminApiV1JsonMapper.extractString(body, "password"), "");
            boolean superuser = AdminApiV1JsonMapper.extractBoolean(body, "superuser", false);
            if (userId.isBlank() || password.isBlank()) {
                AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"userId and password are required\"}");
                return true;
            }
            builtInDatabaseUsersUpdater.upsert(clusterId, config, userId, password, superuser);
            AdminPanelServer.writeJson(exchange, 200, buildBuiltInUsersJson(clusterId));
            return true;
        }
        if ("/api/v1/auth/built-in/users/import".equals(path) && "POST".equals(method)) {
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config =
                stateStore.getSecurityConfig(clusterId).authBuiltInDatabase();
            List<String> lines = AdminApiV1JsonMapper.extractStringList(body, "lines");
            List<BuiltInDatabaseUserService.UserInput> users = new ArrayList<>();
            for (String line : lines) {
                if (line == null || line.isBlank()) {
                    continue;
                }
                String[] parts = line.split(",", 3);
                if (parts.length < 2) {
                    continue;
                }
                users.add(new BuiltInDatabaseUserService.UserInput(
                    parts[0].trim(),
                    parts[1].trim(),
                    parts.length >= 3 && Boolean.parseBoolean(parts[2].trim())
                ));
            }
            int imported = builtInDatabaseUsersUpdater.importUsers(clusterId, config, users);
            AdminPanelServer.writeJson(
                exchange, 200, "{\"imported\":" + imported + ",\"data\":" + buildBuiltInUsersJson(clusterId) + "}");
            return true;
        }
        if (path.startsWith("/api/v1/auth/built-in/users/") && "DELETE".equals(method)) {
            String userId = AdminApiV1JsonMapper.decode(path.substring("/api/v1/auth/built-in/users/".length()));
            builtInDatabaseUsersUpdater.delete(clusterId, userId);
            AdminPanelServer.writeJson(exchange, 200, buildBuiltInUsersJson(clusterId));
            return true;
        }
        return false;
    }

    private boolean handleClientRoutes(
        HttpExchange exchange,
        String method,
        String path,
        Map<String, String> query,
        String clusterId,
        AdminPrincipal adminPrincipal
    ) throws IOException {
        if ("/api/v1/clients".equals(path) && "GET".equals(method)) {
            AdminPanelServer.writeJson(exchange, 200, buildClientsJson(query));
            return true;
        }
        if (path.startsWith("/api/v1/clients/") && path.endsWith("/kick") && "POST".equals(method)) {
            String clientId = AdminApiV1JsonMapper.decode(
                path.substring("/api/v1/clients/".length(), path.length() - "/kick".length()));
            if (clientId == null || clientId.isBlank()) {
                AdminPanelServer.writeJson(exchange, 400, "{\"error\":\"clientId is required\"}");
                return true;
            }
            clientKickUpdater.apply(clusterId, clientId);
            appendAuditLog(
                clusterId,
                "client.kicked",
                resolveAdminSource(exchange, adminPrincipal),
                "{}",
                "{\"clientId\":\"" + AdminApiV1JsonMapper.escape(clientId) + "\"}"
            );
            AdminPanelServer.writeJson(exchange, 200, "{\"success\":true}");
            return true;
        }
        if (path.startsWith("/api/v1/clients/") && "GET".equals(method)) {
            String clientId = AdminApiV1JsonMapper.decode(path.substring("/api/v1/clients/".length()));
            String detailJson = buildClientDetailJson(clusterId, clientId);
            if (detailJson == null) {
                AdminPanelServer.writeJson(exchange, 404, "{\"error\":\"client not found\"}");
            } else {
                AdminPanelServer.writeJson(exchange, 200, detailJson);
            }
            return true;
        }
        return false;
    }

    void appendAuditLog(String clusterId, String action, String source, String beforeJson, String afterJson) {
        long now = System.currentTimeMillis();
        stateStore.appendAuditLog(clusterId, new EmbeddedAdminStateStore.AuditLogEntry(
            clusterId + "-" + now, clusterId, action, source, now, beforeJson, afterJson
        ));
    }

    static String resolveAdminSource(HttpExchange exchange, AdminPrincipal principal) {
        String username = principal == null ? "anonymous" : AdminApiV1JsonMapper.normalize(principal.username(), "anonymous");
        return username + "@" + resolveAuditSource(exchange);
    }

    static String resolveAuditSource(HttpExchange exchange) {
        if (exchange == null || exchange.getRemoteAddress() == null) {
            return "unknown";
        }
        if (exchange.getRemoteAddress().getAddress() != null) {
            return exchange.getRemoteAddress().getAddress().getHostAddress();
        }
        return String.valueOf(exchange.getRemoteAddress());
    }

    private String buildOverviewJson(String clusterId) {
        upsertLocalNodeSnapshot(clusterId);
        upsertLocalClientSnapshots(clusterId);
        List<EmbeddedAdminStateStore.NodeMetrics> nodes = stateStore.listNodeMetrics(clusterId);
        int connections = stateStore.listClientSnapshots(clusterId).size();
        long inbound = 0;
        long outbound = 0;
        long connectAuthFailure = 0;
        long connectAuthError = 0;
        long publishAclDeny = 0;
        long publishAclError = 0;
        long connectAuthMaxMs = 0;
        long publishAclMaxMs = 0;
        StringBuilder nodeJson = new StringBuilder("[");
        for (int i = 0; i < nodes.size(); i++) {
            EmbeddedAdminStateStore.NodeMetrics node = nodes.get(i);
            if (i > 0) {
                nodeJson.append(",");
            }
            inbound += Math.max(0, node.inboundBytes());
            outbound += Math.max(0, node.outboundBytes());
            connectAuthFailure += Math.max(0L, node.connectAuthFailure());
            connectAuthError += Math.max(0L, node.connectAuthError());
            publishAclDeny += Math.max(0L, node.publishAclDeny());
            publishAclError += Math.max(0L, node.publishAclError());
            connectAuthMaxMs = Math.max(connectAuthMaxMs, Math.max(0L, node.connectAuthMaxMs()));
            publishAclMaxMs = Math.max(publishAclMaxMs, Math.max(0L, node.publishAclMaxMs()));
            nodeJson.append(AdminApiV1JsonMapper.toNodeMetricsJson(node));
        }
        nodeJson.append("]");
        return "{"
            + "\"clusterId\":\"" + AdminApiV1JsonMapper.escape(clusterId) + "\","
            + "\"totalConnections\":" + connections + ","
            + "\"totalInboundBytes\":" + inbound + ","
            + "\"totalOutboundBytes\":" + outbound + ","
            + "\"totalConnectAuthFailure\":" + connectAuthFailure + ","
            + "\"totalConnectAuthError\":" + connectAuthError + ","
            + "\"totalPublishAclDeny\":" + publishAclDeny + ","
            + "\"totalPublishAclError\":" + publishAclError + ","
            + "\"maxConnectAuthMs\":" + connectAuthMaxMs + ","
            + "\"maxPublishAclMs\":" + publishAclMaxMs + ","
            + "\"nodes\":" + nodeJson
            + "}";
    }

    private void upsertLocalNodeSnapshot(String clusterId) {
        int connections = sessionRegistry == null ? 0 : sessionRegistry.list().size();
        long inbound = connectionMetrics == null ? 0 : connectionMetrics.getInboundBytes();
        long outbound = connectionMetrics == null ? 0 : connectionMetrics.getOutboundBytes();
        SecurityPipelineMetrics.Snapshot sm = securityMetricsSupplier == null ? null : securityMetricsSupplier.get();
        stateStore.upsertNodeMetrics(clusterId, new EmbeddedAdminStateStore.NodeMetrics(
            nodeId, nodeIp, nodeRole, inbound, outbound, connections, System.currentTimeMillis(),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::connectAuthSuccess),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::connectAuthFailure),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::connectAuthError),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::connectAuthSlow),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::connectAuthAvgMs),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::connectAuthMaxMs),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::publishAclAllow),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::publishAclDeny),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::publishAclError),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::publishAclSlow),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::publishAclAvgMs),
            securityMetricValue(sm, SecurityPipelineMetrics.Snapshot::publishAclMaxMs)
        ));
    }

    private String buildClientsJson(Map<String, String> query) {
        String clusterId = AdminApiV1JsonMapper.normalize(query.get("clusterId"), defaultClusterId);
        String clientIdFilter = AdminApiV1JsonMapper.normalize(query.get("clientId"), "");
        String userNameFilter = AdminApiV1JsonMapper.normalize(query.get("userName"), "");
        int pageNo = AdminApiV1JsonMapper.parseInt(query.get("pageNo"), 1);
        int pageSize = Math.min(Math.max(AdminApiV1JsonMapper.parseInt(query.get("pageSize"), 20), 1), 200);
        upsertLocalClientSnapshots(clusterId);
        List<EmbeddedAdminStateStore.ClientSnapshot> filtered = new ArrayList<>();
        for (EmbeddedAdminStateStore.ClientSnapshot snapshot : stateStore.listClientSnapshots(clusterId)) {
            if (snapshot == null) {
                continue;
            }
            if (!AdminApiV1JsonMapper.containsIgnoreCase(snapshot.clientId(), clientIdFilter)) {
                continue;
            }
            if (!AdminApiV1JsonMapper.containsIgnoreCase(snapshot.username(), userNameFilter)) {
                continue;
            }
            filtered.add(snapshot);
        }
        filtered.sort(Comparator.comparing(EmbeddedAdminStateStore.ClientSnapshot::connectedAt).reversed());
        int from = Math.max((pageNo - 1) * pageSize, 0);
        int to = Math.min(from + pageSize, filtered.size());
        List<EmbeddedAdminStateStore.ClientSnapshot> page = from >= filtered.size() ? List.of() : filtered.subList(from, to);

        StringBuilder records = new StringBuilder();
        for (int i = 0; i < page.size(); i++) {
            if (i > 0) {
                records.append(",");
            }
            records.append(AdminApiV1JsonMapper.toClientRowJson(page.get(i)));
        }
        return "{\"records\":[" + records + "],\"total\":" + filtered.size()
            + ",\"pageNo\":" + pageNo + ",\"pageSize\":" + pageSize + "}";
    }

    private String buildClientDetailJson(String clusterId, String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return null;
        }
        upsertLocalClientSnapshots(clusterId);
        EmbeddedAdminStateStore.ClientSnapshot snapshot = stateStore.getClientSnapshot(clusterId, clientId);
        if (snapshot == null) {
            return null;
        }
        Set<String> topics = new LinkedHashSet<>(snapshot.subscribedTopics());
        StringBuilder topicsJson = new StringBuilder();
        int i = 0;
        for (String topic : topics) {
            if (i++ > 0) {
                topicsJson.append(",");
            }
            topicsJson.append("\"").append(AdminApiV1JsonMapper.escape(topic)).append("\"");
        }
        return "{\"session\":" + AdminApiV1JsonMapper.toClientRowJson(snapshot)
            + ",\"subscribedTopics\":[" + topicsJson + "]}";
    }

    private void upsertLocalClientSnapshots(String clusterId) {
        if (sessionRegistry == null) {
            return;
        }
        Set<String> activeClientIds = new LinkedHashSet<>();
        for (ClientSession session : sessionRegistry.list()) {
            if (session == null) {
                continue;
            }
            activeClientIds.add(session.clientId());
            Set<String> topics = subscriptionRegistry == null
                ? Set.of()
                : new LinkedHashSet<>(subscriptionRegistry.findSubscriptions(session.clientId()).keySet());
            stateStore.upsertClientSnapshot(clusterId, new EmbeddedAdminStateStore.ClientSnapshot(
                session.clientId(),
                nodeId,
                resolveClientIp(session),
                session.keepAliveSeconds(),
                session.connectionType(),
                session.username(),
                session.connectedAt() == null ? 0L : session.connectedAt().toEpochMilli(),
                new ArrayList<>(topics)
            ));
        }
        for (EmbeddedAdminStateStore.ClientSnapshot snapshot : stateStore.listClientSnapshots(clusterId)) {
            if (snapshot != null && nodeId.equals(snapshot.nodeId()) && !activeClientIds.contains(snapshot.clientId())) {
                stateStore.removeClientSnapshot(clusterId, snapshot.clientId());
            }
        }
    }

    private String toAdminSessionJson(AdminPrincipal principal) {
        if (principal == null) {
            return "{\"authenticated\":false}";
        }
        String permissions = principal.superAdmin() ? "[\"*\"]" : "[]";
        AdminSessionStore.Session session = consoleAuth.sessionOf(principal);
        return "{"
            + "\"authenticated\":true,"
            + "\"username\":\"" + AdminApiV1JsonMapper.escape(principal.username()) + "\","
            + "\"role\":\"" + AdminApiV1JsonMapper.escape(principal.role()) + "\","
            + "\"superAdmin\":" + principal.superAdmin() + ","
            + "\"permissions\":" + permissions + ","
            + "\"expiresAt\":" + (session == null ? "null" : Long.toString(session.expiresAtMs())) + ","
            + "\"dashboardToken\":\"" + AdminApiV1JsonMapper.escape(adminAuthRuntime.dashboardToken()) + "\""
            + "}";
    }

    private String buildBuiltInUsersJson(String clusterId) {
        EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config =
            stateStore.getSecurityConfig(clusterId).authBuiltInDatabase();
        List<BuiltInDatabaseUserService.UserRecord> users = builtInDatabaseUserService.listUsers();
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < users.size(); i++) {
            if (i > 0) {
                builder.append(",");
            }
            BuiltInDatabaseUserService.UserRecord record = users.get(i);
            builder.append("{")
                .append("\"userId\":\"").append(AdminApiV1JsonMapper.escape(record.userId())).append("\",")
                .append("\"salted\":").append(record.salted()).append(",")
                .append("\"iterations\":").append(record.iterations()).append(",")
                .append("\"superuser\":").append(record.superuser())
                .append("}");
        }
        builder.append("]");
        return "{"
            + "\"accountType\":\"" + AdminApiV1JsonMapper.escape(config.accountType()) + "\","
            + "\"passwordHashAlgorithm\":\"" + AdminApiV1JsonMapper.escape(config.passwordHashAlgorithm()) + "\","
            + "\"saltPosition\":\"" + AdminApiV1JsonMapper.escape(config.saltPosition()) + "\","
            + "\"records\":" + builder
            + "}";
    }

    private String buildBlacklistJson(String clusterId) {
        List<EmbeddedAdminStateStore.BlacklistEntry> entries = stateStore.listBlacklistEntries(clusterId);
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                builder.append(",");
            }
            builder.append(AdminApiV1JsonMapper.toBlacklistEntryJson(entries.get(i)));
        }
        builder.append("]");
        return "{\"records\":" + builder + "}";
    }

    private static String resolveClientIp(ClientSession session) {
        if (session != null && session.channel() != null && session.channel().remoteAddress() instanceof InetSocketAddress address) {
            if (address.getAddress() != null) {
                return address.getAddress().getHostAddress();
            }
            if (address.getHostString() != null) {
                return address.getHostString();
            }
        }
        return "unknown";
    }

    private static long securityMetricValue(
        SecurityPipelineMetrics.Snapshot snapshot,
        ToLongFunction<SecurityPipelineMetrics.Snapshot> extractor
    ) {
        if (snapshot == null || extractor == null) {
            return 0L;
        }
        return Math.max(0L, extractor.applyAsLong(snapshot));
    }
}
