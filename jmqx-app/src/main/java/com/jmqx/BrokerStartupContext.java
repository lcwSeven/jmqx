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

package com.jmqx;

import com.jmqx.acl.AclProperties;
import com.jmqx.admin.embedded.AdminPanelServer;
import com.jmqx.auth.AuthProperties;
import com.jmqx.bridge.BridgeProperties;
import com.jmqx.cluster.ClusterRoleProvider;
import com.jmqx.cluster.NodeRole;
import com.jmqx.cluster.StaticClusterRoleProvider;
import com.jmqx.cluster.membership.ClusterSeedDiscovery;
import com.jmqx.common.BrokerProperties;
import com.jmqx.config.ClusterSettings;
import com.jmqx.config.JmqxConfig;
import com.jmqx.config.JmqxConfigMappers;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.router.global.GlobalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.session.SessionRegistry;
import com.jmqx.store.retained.RetainedStoreProperties;
import com.jmqx.store.rocksdb.StorageDurabilityMode;
import org.slf4j.Logger;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Set;

/**
 * Loads immutable startup settings and prints the effective broker startup summary.
 */
final class BrokerStartupContext {
    private BrokerStartupContext() {
    }

    static StartupContext load(JmqxConfig config) {
        BrokerProperties brokerProperties = JmqxConfigMappers.loadBrokerProperties(config);
        AuthProperties authProperties = JmqxConfigMappers.loadAuthProperties(config);
        AclProperties aclProperties = JmqxConfigMappers.loadAclProperties(config);
        BridgeProperties bridgeProperties = JmqxConfigMappers.loadBridgeProperties(config);
        RetainedStoreProperties retainedStoreProperties = JmqxConfigMappers.loadRetainedStoreProperties(config);
        String qos1InflightRocksdbPath = config.getString("jmqx.qos1.inflight.rocksdb.path", "data/qos1-inflight-rocksdb");
        String qos2InflightRocksdbPath = config.getString("jmqx.qos2.inflight.rocksdb.path", "data/qos2-inflight-rocksdb");
        boolean willPersistEnabled = config.getBoolean("jmqx.will.persist.enabled", true);
        String willRocksdbPath = config.getString("jmqx.will.persist.rocksdb.path", "data/will-rocksdb");
        AdminSyncSettings adminSyncSettings = loadAdminSyncSettings(config);
        AdminAuthSettings adminAuthSettings = loadAdminAuthSettings(config);
        AdminPanelSettings adminPanelSettings = loadAdminPanelSettings(config);
        int sharedMaxSubscribers = config.getInt("jmqx.shared.maxSubscribersPerGroup", 1000);
        int sharedSlowThreshold = config.getInt("jmqx.shared.slowConsumerStrikeThreshold", 3);
        ClusterDispatchAsyncSettings clusterDispatchAsyncSettings = new ClusterDispatchAsyncSettings(
            config.getBoolean("jmqx.cluster.dispatch.async.enabled", true),
            config.getInt("jmqx.cluster.dispatch.async.queueCapacity", 100000),
            config.getInt("jmqx.cluster.dispatch.async.workerCount", 4),
            config.getInt("jmqx.cluster.dispatch.async.enqueueTimeoutMs", 2)
        );
        StorageAsyncSettings storageAsyncSettings = new StorageAsyncSettings(
            config.getBoolean("jmqx.storage.async.enabled", true),
            config.getInt("jmqx.storage.async.queueCapacity", 20000),
            config.getInt("jmqx.storage.async.workerCount", 2),
            config.getInt("jmqx.storage.async.enqueueTimeoutMs", 2)
        );
        String unifiedRocksdbPath = config.getString("jmqx.storage.rocksdb.path", "data/jmqx-rocksdb");
        StorageDurabilityMode storageDurabilityMode = StorageDurabilityMode.from(
            config.getString("jmqx.storage.durability", "balanced"),
            StorageDurabilityMode.BALANCED
        );
        String nodeId = config.getString("jmqx.node.id", "node-1");
        NodeRole nodeRole = NodeRole.from(config.getString("jmqx.cluster.role", "core"), NodeRole.CORE);
        Set<String> coreEndpoints = ClusterSeedDiscovery.resolveSeeds(config.getStringSet("jmqx.cluster.coreEndpoints"));
        ClusterRoleProvider clusterRoleProvider = new StaticClusterRoleProvider(nodeRole, nodeId, coreEndpoints);
        SessionRegistry sessionRegistry = new LocalSessionRegistry();
        SubscriptionRegistry subscriptionRegistry = new LocalSubscriptionRegistry();
        GlobalSubscriptionRegistry globalSubscriptionRegistry = new DefaultGlobalSubscriptionRegistry();
        ClusterSettings clusterSettings = JmqxConfigMappers.loadClusterSettings(config);
        return new StartupContext(
            brokerProperties,
            authProperties,
            aclProperties,
            bridgeProperties,
            retainedStoreProperties,
            qos1InflightRocksdbPath,
            qos2InflightRocksdbPath,
            willPersistEnabled,
            willRocksdbPath,
            sharedMaxSubscribers,
            sharedSlowThreshold,
            clusterDispatchAsyncSettings,
            storageAsyncSettings,
            unifiedRocksdbPath,
            storageDurabilityMode,
            clusterRoleProvider,
            sessionRegistry,
            subscriptionRegistry,
            globalSubscriptionRegistry,
            clusterSettings,
            adminSyncSettings,
            adminAuthSettings,
            adminPanelSettings
        );
    }

    static void printStartupSummary(Logger log, StartupContext context) {
        BrokerProperties brokerProperties = context.brokerProperties();
        ClusterRoleProvider clusterRoleProvider = context.clusterRoleProvider();
        ClusterSettings clusterSettings = context.clusterSettings();
        log.info("JMQX started on {}:{}", brokerProperties.getHost(), brokerProperties.getPort());
        if (brokerProperties.isMqttsEnabled()) {
            log.info("JMQX mqtts: mqtts://{}:{}", toDisplayHost(brokerProperties.getMqttsHost()), brokerProperties.getMqttsPort());
        }
        if (brokerProperties.isWebsocketEnabled()) {
            log.info("JMQX websocket: ws://{}:{}{}",
                toDisplayHost(brokerProperties.getWebsocketHost()),
                brokerProperties.getWebsocketPort(),
                normalizeWebsocketPath(brokerProperties.getWebsocketPath()));
        }
        if (brokerProperties.isWssEnabled()) {
            log.info("JMQX wss: wss://{}:{}{}",
                toDisplayHost(brokerProperties.getWssHost()),
                brokerProperties.getWssPort(),
                normalizeWebsocketPath(brokerProperties.getWssPath()));
        }
        log.info("AUTH chain: {}", context.authProperties().getChain());
        log.info("ACL chain: {}", context.aclProperties().getChain());
        log.info("BRIDGE enabled={}, types={}, topicFilters={}",
            context.bridgeProperties().isEnabled(),
            context.bridgeProperties().getTypes(),
            context.bridgeProperties().getTopicFilters());
        log.info("RATE_LIMIT clientIdEnabled={}, clientIdPerSecond={}, ipEnabled={}, ipPerSecond={}, connectEnabled={}, connectGlobalPerSecond={}, connectIpPerSecond={}, cleanupIntervalSeconds={}, idleSeconds={}",
            brokerProperties.isRateLimitClientIdEnabled(),
            brokerProperties.getRateLimitClientIdPerSecond(),
            brokerProperties.isRateLimitIpEnabled(),
            brokerProperties.getRateLimitIpPerSecond(),
            brokerProperties.isRateLimitConnectEnabled(),
            brokerProperties.getRateLimitConnectGlobalPerSecond(),
            brokerProperties.getRateLimitConnectIpPerSecond(),
            brokerProperties.getRateLimitCleanupIntervalSeconds(),
            brokerProperties.getRateLimitIdleSeconds());
        log.info("BROKER maxWillPayloadBytes={}, maxSubscriptionsPerClient={}",
            brokerProperties.getMaxWillPayloadBytes(),
            brokerProperties.getMaxSubscriptionsPerClient());
        log.info("RETAINED maxEntries={}, maxBytes={}, maxPayloadBytes={}, rocksdbPath={}, enabled={}, overflowStrategy={}",
            context.retainedStoreProperties().getMaxEntries(),
            context.retainedStoreProperties().getMaxBytes(),
            context.retainedStoreProperties().getMaxPayloadBytes(),
            context.retainedStoreProperties().getRocksdbPath(),
            context.retainedStoreProperties().isRetainedEnabled(),
            context.retainedStoreProperties().getOverflowStrategy());
        log.info("QOS1 inflight rocksdbPath={}", context.qos1InflightRocksdbPath());
        log.info("QOS2 inflight rocksdbPath={}", context.qos2InflightRocksdbPath());
        log.info("WILL persist enabled={}, rocksdbPath={}", context.willPersistEnabled(), context.willRocksdbPath());
        log.info("SHARED maxSubscribersPerGroup={}, slowConsumerStrikeThreshold={}",
            context.sharedMaxSubscribers(),
            context.sharedSlowThreshold());
        log.info("CLUSTER-DISPATCH asyncEnabled={}, queueCapacity={}, workerCount={}, enqueueTimeoutMs={}",
            context.clusterDispatchAsyncSettings().enabled(),
            context.clusterDispatchAsyncSettings().queueCapacity(),
            context.clusterDispatchAsyncSettings().workerCount(),
            context.clusterDispatchAsyncSettings().enqueueTimeoutMs());
        log.info("STORE-ASYNC enabled={}, queueCapacity={}, workerCount={}, enqueueTimeoutMs={}",
            context.storageAsyncSettings().enabled(),
            context.storageAsyncSettings().queueCapacity(),
            context.storageAsyncSettings().workerCount(),
            context.storageAsyncSettings().enqueueTimeoutMs());
        log.info("ADMIN-SYNC enabled={}, url={}, clusterId={}, nodeIp={}, metricsIntervalMs={}, dashboardPublishIntervalMs={}",
            context.adminSyncSettings().enabled(),
            context.adminSyncSettings().url(),
            context.adminSyncSettings().clusterId(),
            context.adminSyncSettings().nodeIp(),
            context.adminSyncSettings().metricsIntervalMs(),
            context.adminSyncSettings().dashboardPublishIntervalMs());
        log.info("ADMIN-PANEL enabled={}, host={}, port={}, path={}, backendUrl={}",
            context.adminPanelSettings().enabled(),
            context.adminPanelSettings().host(),
            context.adminPanelSettings().port(),
            context.adminPanelSettings().basePath(),
            context.adminPanelSettings().backendUrl());
        log.info("CLUSTER role={}, nodeId={}, transport=netty, coreEndpoints={}, coreBindHost={}, coreBindPort={}, nettyRequestTimeoutMs={}, reconnectBackoffMs={}, ackBatchSize={}, ackFlushIntervalMs={}, replicantMaxInFlightEvents={}, replicantPushBatchSize={}, nodeDownCleanupDelayMs={}, messageBindHost={}, messageBindPort={}, nodeEndpoints={}, replayMaxEvents={}, raftGroupId={}, raftServerId={}, raftInitialConf={}, raftDataPath={}",
            clusterRoleProvider.role(),
            clusterRoleProvider.nodeId(),
            clusterRoleProvider.coreEndpoints(),
            clusterSettings.coreBindHost(),
            clusterSettings.coreBindPort(),
            clusterSettings.clusterRequestTimeoutMs(),
            clusterSettings.clusterReconnectBackoffMs(),
            clusterSettings.clusterAckBatchSize(),
            clusterSettings.clusterAckFlushIntervalMs(),
            clusterSettings.clusterReplicantMaxInFlightEvents(),
            clusterSettings.clusterReplicantPushBatchSize(),
            clusterSettings.clusterNodeDownCleanupDelayMs(),
            clusterSettings.clusterMessageBindHost(),
            clusterSettings.clusterMessageBindPort(),
            clusterSettings.clusterNodeEndpoints(),
            clusterSettings.clusterReplayMaxEvents(),
            clusterSettings.raftGroupId(),
            clusterSettings.raftServerId(),
            clusterSettings.raftInitialConf(),
            clusterSettings.raftDataPath());
    }

    static String resolveLocalNodeIp() {
        String fromJvm = System.getProperty("jmqx.node.ip");
        if (fromJvm != null && !fromJvm.isBlank()) {
            return fromJvm.trim();
        }
        String fromEnv = System.getenv("JMQX_NODE_IP");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv.trim();
        }
        try {
            InetAddress localHost = InetAddress.getLocalHost();
            if (localHost instanceof Inet4Address) {
                return localHost.getHostAddress();
            }
            return localHost.getHostAddress();
        } catch (Exception ignored) {
            return "unknown";
        }
    }

    static String toDisplayHost(String host) {
        if (host == null || host.isBlank()) {
            return "127.0.0.1";
        }
        if ("0.0.0.0".equals(host) || "::".equals(host) || "::0".equals(host) || "*".equals(host)) {
            return "127.0.0.1";
        }
        return host;
    }

    static String normalizeWebsocketPath(String path) {
        if (path == null || path.isBlank()) {
            return "/mqtt";
        }
        return path.startsWith("/") ? path : "/" + path;
    }

    private static AdminSyncSettings loadAdminSyncSettings(JmqxConfig config) {
        return new AdminSyncSettings(
            config.getBoolean("jmqx.admin.enabled", false),
            config.getString("jmqx.admin.url", "http://127.0.0.1:18081"),
            config.getString("jmqx.admin.clusterId", "default"),
            config.getString("jmqx.admin.nodeIp", ""),
            config.getInt("jmqx.admin.http.connectTimeoutMs", 1500),
            config.getInt("jmqx.admin.http.requestTimeoutMs", 3000),
            config.getInt("jmqx.admin.metrics.intervalMs", 5000),
            config.getInt("jmqx.admin.dashboard.publishIntervalMs", 2000)
        );
    }

    private static AdminAuthSettings loadAdminAuthSettings(JmqxConfig config) {
        return new AdminAuthSettings(
            config.getString("jmqx.admin.auth.username", "admin"),
            config.getString("jmqx.admin.auth.password", "public"),
            config.getString("jmqx.admin.auth.role", "super_admin")
        );
    }

    private static AdminPanelSettings loadAdminPanelSettings(JmqxConfig config) {
        return new AdminPanelSettings(
            config.getBoolean("jmqx.admin.panel.enabled", true),
            // Loopback by default: containers and clusters opt in explicitly.
            config.getString("jmqx.admin.panel.host", "127.0.0.1"),
            config.getInt("jmqx.admin.panel.port", 18081),
            config.getString("jmqx.admin.panel.basePath", "/admin"),
            config.getString("jmqx.admin.panel.backendUrl", "http://127.0.0.1:18080"),
            config.getBoolean("jmqx.admin.panel.persistence.enabled", true),
            config.getString("jmqx.admin.panel.persistence.rocksdb.path", "data/admin-state-rocksdb"),
            config.getString("jmqx.admin.panel.internalToken", ""),
            config.getInt("jmqx.admin.panel.maxRequestBodyBytes", AdminPanelServer.DEFAULT_MAX_REQUEST_BODY_BYTES),
            AdminPanelServer.Options.defaults(),
            new AdminPanelServer.Options(
                config.getBoolean("jmqx.admin.panel.tls.enabled", false),
                config.getString("jmqx.admin.panel.tls.certChainFile", ""),
                config.getString("jmqx.admin.panel.tls.privateKeyFile", ""),
                config.getString("jmqx.admin.panel.tls.privateKeyPassword", ""),
                config.getLong("jmqx.admin.panel.session.idleTimeoutSeconds", 1800L),
                config.getLong("jmqx.admin.panel.session.absoluteTimeoutSeconds", 43200L),
                config.getInt("jmqx.admin.panel.session.maxSessions", 100),
                config.getInt("jmqx.admin.panel.login.maxFailures", 5),
                config.getLong("jmqx.admin.panel.login.windowSeconds", 60L),
                config.getLong("jmqx.admin.panel.login.baseLockSeconds", 30L),
                config.getLong("jmqx.admin.panel.login.maxLockSeconds", 600L)
            )
        );
    }

    /** Immutable startup inputs shared across the staged bootstrap modules. */
    record StartupContext(
        BrokerProperties brokerProperties,
        AuthProperties authProperties,
        AclProperties aclProperties,
        BridgeProperties bridgeProperties,
        RetainedStoreProperties retainedStoreProperties,
        String qos1InflightRocksdbPath,
        String qos2InflightRocksdbPath,
        boolean willPersistEnabled,
        String willRocksdbPath,
        int sharedMaxSubscribers,
        int sharedSlowThreshold,
        ClusterDispatchAsyncSettings clusterDispatchAsyncSettings,
        StorageAsyncSettings storageAsyncSettings,
        String unifiedRocksdbPath,
        StorageDurabilityMode storageDurabilityMode,
        ClusterRoleProvider clusterRoleProvider,
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        GlobalSubscriptionRegistry globalSubscriptionRegistry,
        ClusterSettings clusterSettings,
        AdminSyncSettings adminSyncSettings,
        AdminAuthSettings adminAuthSettings,
        AdminPanelSettings adminPanelSettings
    ) {
    }

    record ClusterDispatchAsyncSettings(boolean enabled, int queueCapacity, int workerCount, int enqueueTimeoutMs) {
    }

    record StorageAsyncSettings(boolean enabled, int queueCapacity, int workerCount, int enqueueTimeoutMs) {
    }

    record AdminSyncSettings(
        boolean enabled,
        String url,
        String clusterId,
        String nodeIp,
        int connectTimeoutMs,
        int requestTimeoutMs,
        int metricsIntervalMs,
        int dashboardPublishIntervalMs
    ) {
    }

    record AdminAuthSettings(String username, String password, String role) {
    }

    record AdminPanelSettings(
        boolean enabled,
        String host,
        int port,
        String basePath,
        String backendUrl,
        boolean persistenceEnabled,
        String persistenceRocksdbPath,
        String internalToken,
        int maxRequestBodyBytes,
        AdminPanelServer.Options defaultOptions,
        AdminPanelServer.Options options
    ) {
        AdminPanelServer.Options consoleOptions() {
            return options == null ? defaultOptions : options;
        }
    }
}
