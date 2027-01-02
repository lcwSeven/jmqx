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

import com.jmqx.acl.AclAuthorizerFactory;
import com.jmqx.acl.ReloadableAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.admin.HttpAdminReporter;
import com.jmqx.admin.embedded.AdminAuthRuntime;
import com.jmqx.admin.embedded.AdminConfigCodec;
import com.jmqx.admin.embedded.AdminPanelServer;
import com.jmqx.admin.embedded.AdminStateRepository;
import com.jmqx.admin.embedded.BuiltInDatabaseUserService;
import com.jmqx.admin.embedded.EmbeddedAdminStateStore;
import com.jmqx.admin.embedded.RocksDbAdminStateStore;
import com.jmqx.auth.AuthProviderFactory;
import com.jmqx.auth.AuthRequest;
import com.jmqx.auth.BuiltInUserStore;
import com.jmqx.auth.BuiltInUserStoreRegistry;
import com.jmqx.auth.ReloadableAuthProvider;
import com.jmqx.bridge.MessageBridgeFactory;
import com.jmqx.bridge.ReloadableMessageBridge;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.broker.core.SecurityPipelineMetrics;
import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.protocol.RuntimeClientBlacklist;
import com.jmqx.session.SessionRegistry;
import com.jmqx.store.async.AsyncQos1InflightStore;
import com.jmqx.store.async.AsyncWillMessageStore;
import com.jmqx.store.async.SharedAsyncStoreExecutor;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.rocksdb.RocksDbQos1InflightStore;
import com.jmqx.store.rocksdb.RocksDbQos2InflightStore;
import com.jmqx.store.rocksdb.RocksDbRetainedMessageStore;
import com.jmqx.store.rocksdb.RocksDbWillMessageStore;
import com.jmqx.store.rocksdb.StorageDurabilityMode;
import com.jmqx.store.rocksdb.UnifiedRocksDbEngine;
import com.jmqx.store.will.WillMessageStore;
import com.jmqx.transport.ConnectionMetrics;
import org.rocksdb.ColumnFamilyHandle;
import org.rocksdb.RocksDBException;
import org.rocksdb.RocksIterator;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToLongFunction;

/**
 * Bootstraps storage engines, security/auth/ACL runtimes, message bridges,
 * dashboard telemetry publishing, and the embedded Admin Panel server.
 */
final class BrokerControlPlaneBootstrap {
    private BrokerControlPlaneBootstrap() {
    }

    static JmqxApplication.RuntimeStores buildRuntimeStores(Logger log, BrokerStartupContext.StartupContext context) {
        UnifiedRocksDbEngine unifiedEngine = new UnifiedRocksDbEngine(
            context.unifiedRocksdbPath(),
            context.storageDurabilityMode()
        );
        BuiltInUserStore unifiedUserStore = new UnifiedBuiltInUserStore(log, unifiedEngine);
        BuiltInUserStoreRegistry.register(context.authProperties().getBuiltInDatabasePath(), unifiedUserStore);
        RetainedMessageStore retainedMessageStore =
            new RocksDbRetainedMessageStore(unifiedEngine, context.retainedStoreProperties());
        SharedAsyncStoreExecutor sharedAsyncStoreExecutor = buildSharedAsyncStoreExecutor(context.storageAsyncSettings());
        Qos1InflightStore qos1InflightStore = buildQos1InflightStore(context, unifiedEngine, sharedAsyncStoreExecutor);
        Qos2InflightStore qos2InflightStore = buildQos2InflightStore(context, unifiedEngine);
        WillMessageStore willMessageStore = buildWillMessageStore(context, unifiedEngine, sharedAsyncStoreExecutor);
        return new JmqxApplication.RuntimeStores(
            unifiedEngine,
            retainedMessageStore,
            sharedAsyncStoreExecutor,
            qos1InflightStore,
            qos2InflightStore,
            willMessageStore
        );
    }

    static JmqxApplication.SecurityRuntime buildSecurityRuntime(Logger log, BrokerStartupContext.StartupContext context) {
        AdminStateRepository adminStateRepository = buildAdminStateRepository(context.adminPanelSettings());
        String clusterId = context.adminSyncSettings().clusterId();
        EmbeddedAdminStateStore.SecurityConfig initialSecurityConfig = adminStateRepository.hasSecurityConfig(clusterId)
            ? adminStateRepository.getSecurityConfig(clusterId)
            : BrokerConfigApplier.buildInitialSecurityConfig(context.authProperties(), context.aclProperties());
        ReloadableAuthProvider authProvider = new ReloadableAuthProvider(AuthProviderFactory.create(context.authProperties()));
        ReloadableAclAuthorizer aclAuthorizer = new ReloadableAclAuthorizer(AclAuthorizerFactory.create(context.aclProperties()));
        BrokerConfigApplier.applyRuntimeSecurityConfig(
            context.authProperties(), context.aclProperties(), authProvider, aclAuthorizer, initialSecurityConfig
        );
        AdminAuthRuntime adminAuthRuntime = new AdminAuthRuntime(
            resolveAdminAuthConfig(log, adminStateRepository, context.adminAuthSettings())
        );
        RuntimeClientBlacklist clientBlacklist = new RuntimeClientBlacklist();
        loadPersistedBlacklistEntries(adminStateRepository, clusterId, clientBlacklist);
        BuiltInDatabaseUserService builtInDatabaseUserService = new BuiltInDatabaseUserService();
        ClientAuthenticator clientAuthenticator = buildClientAuthenticator(adminAuthRuntime, authProvider);
        return new JmqxApplication.SecurityRuntime(
            adminStateRepository,
            initialSecurityConfig,
            authProvider,
            aclAuthorizer,
            adminAuthRuntime,
            clientBlacklist,
            clientAuthenticator,
            builtInDatabaseUserService
        );
    }

    static JmqxApplication.BridgeRuntime buildBridgeRuntime(
        BrokerStartupContext.StartupContext context,
        AdminStateRepository adminStateRepository
    ) {
        ReloadableMessageBridge messageBridge = new ReloadableMessageBridge(
            MessageBridgeFactory.create(context.bridgeProperties())
        );
        String clusterId = context.adminSyncSettings().clusterId();
        EmbeddedAdminStateStore.BridgeConfig initialBridgeConfig = adminStateRepository.hasBridgeConfig(clusterId)
            ? adminStateRepository.getBridgeConfig(clusterId)
            : BrokerConfigApplier.buildInitialBridgeConfig(context.bridgeProperties());
        return new JmqxApplication.BridgeRuntime(messageBridge, initialBridgeConfig, new AtomicReference<>());
    }

    static AdminReporter buildAdminReporter(
        BrokerStartupContext.AdminSyncSettings settings,
        AdminAuthRuntime adminAuthRuntime,
        String nodeId,
        SessionRegistry sessionRegistry,
        ConnectionMetrics connectionMetrics
    ) {
        if (settings == null || !settings.enabled()) {
            return AdminReporter.NOOP;
        }
        String nodeIp = (settings.nodeIp() == null || settings.nodeIp().isBlank())
            ? BrokerStartupContext.resolveLocalNodeIp()
            : settings.nodeIp();
        return new HttpAdminReporter(
            settings.url(),
            settings.clusterId(),
            adminAuthRuntime == null ? new AdminAuthRuntime(AdminAuthRuntime.Config.defaults()) : adminAuthRuntime,
            nodeId,
            nodeIp,
            sessionRegistry,
            connectionMetrics,
            settings.connectTimeoutMs(),
            settings.requestTimeoutMs(),
            settings.metricsIntervalMs()
        );
    }

    static ScheduledExecutorService startDashboardPublisher(
        MqttBrokerMessageHandler brokerMessageHandler,
        String nodeId,
        String nodeRole,
        String clusterId,
        String configuredNodeIp,
        SessionRegistry sessionRegistry,
        ConnectionMetrics connectionMetrics,
        long publishIntervalMs
    ) {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "jmqx-dashboard-publisher");
            thread.setDaemon(true);
            return thread;
        });
        String safeClusterId = (clusterId == null || clusterId.isBlank()) ? "default" : clusterId.trim();
        String safeNodeIp = (configuredNodeIp == null || configuredNodeIp.isBlank())
            ? BrokerStartupContext.resolveLocalNodeIp()
            : configuredNodeIp;
        final String topic = "$SYS/dashboard/" + safeClusterId + "/cluster/overview";
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                int connectedClients = sessionRegistry == null ? 0 : sessionRegistry.list().size();
                SecurityPipelineMetrics.Snapshot s =
                    brokerMessageHandler == null ? null : brokerMessageHandler.securityPipelineMetricsSnapshot();
                String payload = "{"
                    + "\"clusterId\":\"" + safeJson(safeClusterId) + "\","
                    + "\"nodeId\":\"" + safeJson(nodeId) + "\","
                    + "\"role\":\"" + safeJson(nodeRole) + "\","
                    + "\"nodeIp\":\"" + safeJson(safeNodeIp) + "\","
                    + "\"connections\":" + connectedClients + ","
                    + "\"inboundBytes\":" + connectionMetrics.getInboundBytes() + ","
                    + "\"outboundBytes\":" + connectionMetrics.getOutboundBytes() + ","
                    + "\"connectAuthSuccess\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::connectAuthSuccess) + ","
                    + "\"connectAuthFailure\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::connectAuthFailure) + ","
                    + "\"connectAuthError\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::connectAuthError) + ","
                    + "\"connectAuthSlow\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::connectAuthSlow) + ","
                    + "\"connectAuthAvgMs\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::connectAuthAvgMs) + ","
                    + "\"connectAuthMaxMs\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::connectAuthMaxMs) + ","
                    + "\"publishAclAllow\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::publishAclAllow) + ","
                    + "\"publishAclDeny\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::publishAclDeny) + ","
                    + "\"publishAclError\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::publishAclError) + ","
                    + "\"publishAclSlow\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::publishAclSlow) + ","
                    + "\"publishAclAvgMs\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::publishAclAvgMs) + ","
                    + "\"publishAclMaxMs\":" + metricValue(s, SecurityPipelineMetrics.Snapshot::publishAclMaxMs) + ","
                    + "\"timestamp\":" + System.currentTimeMillis()
                    + "}";
                assert brokerMessageHandler != null;
                brokerMessageHandler.publishSystemTopic(topic, payload.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {
                // Skip one dashboard tick on transient failure.
            }
        }, 1500, Math.max(500, publishIntervalMs), TimeUnit.MILLISECONDS);
        return scheduler;
    }

    static AdminPanelServer buildAdminPanelServer(
        BrokerStartupContext.StartupContext context,
        JmqxApplication.SecurityRuntime securityRuntime,
        JmqxApplication.BridgeRuntime bridgeRuntime,
        JmqxApplication.MetadataRuntime metadataRuntime,
        ConnectionMetrics connectionMetrics,
        MqttBrokerMessageHandler brokerMessageHandler
    ) {
        BrokerStartupContext.AdminPanelSettings settings = context.adminPanelSettings();
        AdminPanelServer server = new AdminPanelServer(
            settings.host(),
            settings.port(),
            settings.basePath(),
            settings.backendUrl(),
            securityRuntime.adminAuthRuntime(),
            context.adminSyncSettings().clusterId(),
            context.clusterRoleProvider().nodeId(),
            BrokerStartupContext.resolveLocalNodeIp(),
            context.clusterRoleProvider().role().name(),
            context.sessionRegistry(),
            context.subscriptionRegistry(),
            connectionMetrics,
            () -> brokerMessageHandler == null ? null : brokerMessageHandler.securityPipelineMetricsSnapshot(),
            securityRuntime.adminStateRepository(),
            securityRuntime.initialSecurityConfig(),
            BrokerConfigApplier.buildInitialClusterConfig(context),
            bridgeRuntime.initialBridgeConfig(),
            buildSecurityConfigUpdater(context, metadataRuntime),
            buildClusterConfigUpdater(context, metadataRuntime),
            buildBridgeConfigUpdater(context, metadataRuntime),
            buildClientKickUpdater(context, metadataRuntime),
            buildBlacklistUpdater(context, metadataRuntime),
            buildBuiltInDatabaseUsersUpdater(context, metadataRuntime, securityRuntime.builtInDatabaseUserService()),
            securityRuntime.builtInDatabaseUserService()
        );
        server.setEndpointsReady(false);
        server.setInternalToken(settings.internalToken());
        server.setMaxRequestBodyBytes(settings.maxRequestBodyBytes());
        server.configure(settings.consoleOptions());
        if (settings.enabled()) {
            server.start();
        }
        return server;
    }

    private static SharedAsyncStoreExecutor buildSharedAsyncStoreExecutor(BrokerStartupContext.StorageAsyncSettings settings) {
        if (settings == null || !settings.enabled()) {
            return null;
        }
        return new SharedAsyncStoreExecutor(
            "jmqx-store-async", settings.queueCapacity(), settings.workerCount(), settings.enqueueTimeoutMs()
        );
    }

    private static Qos1InflightStore buildQos1InflightStore(
        BrokerStartupContext.StartupContext context,
        UnifiedRocksDbEngine unifiedEngine,
        SharedAsyncStoreExecutor sharedAsyncStoreExecutor
    ) {
        if (context.storageDurabilityMode() == StorageDurabilityMode.MEMORY_FIRST) {
            return Qos1InflightStore.NOOP;
        }
        Qos1InflightStore store = new RocksDbQos1InflightStore(unifiedEngine);
        return (!context.storageAsyncSettings().enabled() || sharedAsyncStoreExecutor == null)
            ? store
            : new AsyncQos1InflightStore(store, sharedAsyncStoreExecutor);
    }

    private static Qos2InflightStore buildQos2InflightStore(
        BrokerStartupContext.StartupContext context,
        UnifiedRocksDbEngine unifiedEngine
    ) {
        if (context.storageDurabilityMode() == StorageDurabilityMode.MEMORY_FIRST) {
            return Qos2InflightStore.NOOP;
        }
        // QoS 2 prefers synchronous persistence to keep the post-ACK crash window small.
        return new RocksDbQos2InflightStore(unifiedEngine);
    }

    private static WillMessageStore buildWillMessageStore(
        BrokerStartupContext.StartupContext context,
        UnifiedRocksDbEngine unifiedEngine,
        SharedAsyncStoreExecutor sharedAsyncStoreExecutor
    ) {
        if (!context.willPersistEnabled() || context.storageDurabilityMode() == StorageDurabilityMode.MEMORY_FIRST) {
            return WillMessageStore.NOOP;
        }
        WillMessageStore store = new RocksDbWillMessageStore(unifiedEngine);
        return (!context.storageAsyncSettings().enabled() || sharedAsyncStoreExecutor == null)
            ? store
            : new AsyncWillMessageStore(store, sharedAsyncStoreExecutor);
    }

    private static AdminStateRepository buildAdminStateRepository(BrokerStartupContext.AdminPanelSettings settings) {
        if (settings == null || !settings.persistenceEnabled()) {
            return new EmbeddedAdminStateStore();
        }
        return new RocksDbAdminStateStore(settings.persistenceRocksdbPath());
    }

    private static AdminAuthRuntime.Config resolveAdminAuthConfig(
        Logger log,
        AdminStateRepository adminStateRepository,
        BrokerStartupContext.AdminAuthSettings adminAuthSettings
    ) {
        if (adminStateRepository != null && adminStateRepository.hasAdminAuthConfig()) {
            AdminAuthRuntime.Config persisted = adminStateRepository.getAdminAuthConfig();
            if (persisted != null) {
                return persisted.normalize();
            }
        }
        String configuredPassword = adminAuthSettings == null ? null : adminAuthSettings.password();
        if (JmqxApplication.isWellKnownDefaultPassword(configuredPassword)) {
            configuredPassword = AdminAuthRuntime.randomToken();
            log.warn("JMQX admin console: generated initial password for user '{}': {}  "
                + "(change it in the console, or set -Djmqx.admin.auth.password to choose your own)",
                adminAuthSettings == null ? "admin" : adminAuthSettings.username(), configuredPassword);
        }
        AdminAuthRuntime.Config fallback = new AdminAuthRuntime.Config(
            adminAuthSettings == null ? "admin" : adminAuthSettings.username(),
            configuredPassword,
            adminAuthSettings == null ? "super_admin" : adminAuthSettings.role()
        ).normalize();
        if (adminStateRepository != null && !adminStateRepository.hasAdminAuthConfig()) {
            adminStateRepository.setAdminAuthConfig(fallback);
        }
        return fallback;
    }

    private static void loadPersistedBlacklistEntries(
        AdminStateRepository adminStateRepository,
        String clusterId,
        ClientBlacklist clientBlacklist
    ) {
        if (adminStateRepository == null || clientBlacklist == null) {
            return;
        }
        String effectiveClusterId = (clusterId == null || clusterId.isBlank()) ? "default" : clusterId.trim();
        for (EmbeddedAdminStateStore.BlacklistEntry entry : adminStateRepository.listBlacklistEntries(effectiveClusterId)) {
            if (entry != null) {
                clientBlacklist.upsert(entry.type(), entry.value());
            }
        }
    }

    private static ClientAuthenticator buildClientAuthenticator(
        AdminAuthRuntime adminAuthRuntime,
        ReloadableAuthProvider authProvider
    ) {
        return new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                if (isAdminDashboardClient(adminAuthRuntime, clientId, password)) {
                    return AuthResult.allow(true);
                }
                return authProvider.authenticateResult(new AuthRequest(clientId, username, password));
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                if (isAdminDashboardClient(adminAuthRuntime, clientId, password)) {
                    return AuthResult.allow(true);
                }
                return authProvider.tryAuthenticateFast(new AuthRequest(clientId, username, password));
            }

            @Override
            public CompletableFuture<AuthResult> authenticateAsync(String clientId, String username, String password) {
                if (isAdminDashboardClient(adminAuthRuntime, clientId, password)) {
                    return CompletableFuture.completedFuture(AuthResult.allow(true));
                }
                return authProvider.authenticateAsync(new AuthRequest(clientId, username, password));
            }

            @Override
            public void evictCache(String clientId, String username) {
                authProvider.evictCache(clientId, username);
            }
        };
    }

    private static boolean isAdminDashboardClient(AdminAuthRuntime adminAuthRuntime, String clientId, String password) {
        if (adminAuthRuntime == null || clientId == null || !clientId.startsWith(JmqxApplication.DASHBOARD_CLIENT_ID_PREFIX)) {
            return false;
        }
        return adminAuthRuntime.matchesDashboardToken(password);
    }

    private static AdminPanelServer.SecurityConfigUpdater buildSecurityConfigUpdater(
        BrokerStartupContext.StartupContext context,
        JmqxApplication.MetadataRuntime metadataRuntime
    ) {
        return (clusterId, securityConfig) -> metadataRuntime.gateway().submit(new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_SECURITY_NAMESPACE,
            "upsert",
            clusterId,
            AdminConfigCodec.encodeSecurityConfigToString(securityConfig),
            context.clusterRoleProvider().nodeId()
        ));
    }

    private static AdminPanelServer.ClusterConfigUpdater buildClusterConfigUpdater(
        BrokerStartupContext.StartupContext context,
        JmqxApplication.MetadataRuntime metadataRuntime
    ) {
        return (clusterId, clusterConfig) -> metadataRuntime.gateway().submit(new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_CLUSTER_NAMESPACE,
            "upsert",
            clusterId,
            AdminConfigCodec.encodeClusterConfigToString(clusterConfig),
            context.clusterRoleProvider().nodeId()
        ));
    }

    private static AdminPanelServer.BridgeConfigUpdater buildBridgeConfigUpdater(
        BrokerStartupContext.StartupContext context,
        JmqxApplication.MetadataRuntime metadataRuntime
    ) {
        return (clusterId, bridgeConfig) -> metadataRuntime.gateway().submit(new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BRIDGE_NAMESPACE,
            "upsert",
            clusterId,
            AdminConfigCodec.encodeBridgeConfigToString(bridgeConfig),
            context.clusterRoleProvider().nodeId()
        ));
    }

    private static AdminPanelServer.ClientKickUpdater buildClientKickUpdater(
        BrokerStartupContext.StartupContext context,
        JmqxApplication.MetadataRuntime metadataRuntime
    ) {
        return (clusterId, clientId) -> metadataRuntime.gateway().submit(new MetadataCommand(
            ClusterMetadataCommandApplier.SESSION_NAMESPACE,
            "kick",
            clientId,
            "admin",
            context.clusterRoleProvider().nodeId()
        ));
    }

    private static AdminPanelServer.BlacklistUpdater buildBlacklistUpdater(
        BrokerStartupContext.StartupContext context,
        JmqxApplication.MetadataRuntime metadataRuntime
    ) {
        return new AdminPanelServer.BlacklistUpdater() {
            @Override
            public void upsert(String clusterId, EmbeddedAdminStateStore.BlacklistEntry entry) {
                metadataRuntime.gateway().submit(new MetadataCommand(
                    ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE,
                    "upsert",
                    clusterId,
                    AdminConfigCodec.encodeBlacklistEntryToString(entry),
                    context.clusterRoleProvider().nodeId()
                ));
            }

            @Override
            public void delete(String clusterId, String type, String value) {
                metadataRuntime.gateway().submit(new MetadataCommand(
                    ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE,
                    "delete",
                    clusterId,
                    AdminConfigCodec.encodeBlacklistEntryToString(new EmbeddedAdminStateStore.BlacklistEntry(
                        type, value, System.currentTimeMillis(), context.clusterRoleProvider().nodeId()
                    )),
                    context.clusterRoleProvider().nodeId()
                ));
            }
        };
    }

    private static AdminPanelServer.BuiltInDatabaseUsersUpdater buildBuiltInDatabaseUsersUpdater(
        BrokerStartupContext.StartupContext context,
        JmqxApplication.MetadataRuntime metadataRuntime,
        BuiltInDatabaseUserService builtInDatabaseUserService
    ) {
        return new AdminPanelServer.BuiltInDatabaseUsersUpdater() {
            @Override
            public void upsert(
                String clusterId,
                EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
                String userId,
                String password,
                boolean superuser
            ) {
                String encodedCredential = builtInDatabaseUserService.encodeUserCredential(config, password, superuser);
                metadataRuntime.gateway().submit(new MetadataCommand(
                    ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE,
                    "upsert",
                    userId,
                    encodedCredential,
                    context.clusterRoleProvider().nodeId()
                ));
            }

            @Override
            public int importUsers(
                String clusterId,
                EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
                List<BuiltInDatabaseUserService.UserInput> users
            ) {
                if (users == null) {
                    return 0;
                }
                int count = 0;
                for (BuiltInDatabaseUserService.UserInput user : users) {
                    if (user == null || user.userId() == null || user.userId().isBlank()
                        || user.password() == null || user.password().isBlank()) {
                        continue;
                    }
                    upsert(clusterId, config, user.userId(), user.password(), user.superuser());
                    count++;
                }
                return count;
            }

            @Override
            public void delete(String clusterId, String userId) {
                metadataRuntime.gateway().submit(new MetadataCommand(
                    ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE,
                    "delete",
                    userId,
                    "",
                    context.clusterRoleProvider().nodeId()
                ));
            }

            @Override
            public void deleteAll(String clusterId) {
                metadataRuntime.gateway().submit(new MetadataCommand(
                    ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE,
                    "clear",
                    "",
                    "",
                    context.clusterRoleProvider().nodeId()
                ));
            }
        };
    }

    private static long metricValue(
        SecurityPipelineMetrics.Snapshot snapshot,
        ToLongFunction<SecurityPipelineMetrics.Snapshot> extractor
    ) {
        return (snapshot == null || extractor == null) ? 0L : extractor.applyAsLong(snapshot);
    }

    private static String safeJson(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** Built-in auth user store backed by RocksDB {@code cf_builtin_auth} with a read-through cache. */
    private static final class UnifiedBuiltInUserStore implements BuiltInUserStore {
        private final Logger log;
        private final UnifiedRocksDbEngine engine;
        private final ColumnFamilyHandle cf;
        private final ConcurrentMap<String, Optional<String>> cache = new ConcurrentHashMap<>();

        private UnifiedBuiltInUserStore(Logger log, UnifiedRocksDbEngine engine) {
            this.log = log;
            this.engine = engine;
            this.cf = engine.cfBuiltinAuth();
        }

        @Override
        public String get(String principal) {
            if (principal == null || principal.isBlank()) {
                return null;
            }
            Optional<String> cached = cache.get(principal);
            if (cached != null) {
                return cached.orElse(null);
            }
            try {
                byte[] raw = engine.get(cf, principal.getBytes(StandardCharsets.UTF_8));
                String value = raw == null ? null : new String(raw, StandardCharsets.UTF_8);
                cache.put(principal, Optional.ofNullable(value));
                return value;
            } catch (RocksDBException exception) {
                log.warn("Read unified built-in auth user failed principal={}", principal, exception);
                return null;
            }
        }

        @Override
        public Map<String, String> listAll() {
            Map<String, String> result = new LinkedHashMap<>();
            try (RocksIterator iterator = engine.newIterator(cf)) {
                for (iterator.seekToFirst(); iterator.isValid(); iterator.next()) {
                    String key = new String(iterator.key(), StandardCharsets.UTF_8);
                    String value = new String(iterator.value(), StandardCharsets.UTF_8);
                    result.put(key, value);
                    cache.put(key, Optional.of(value));
                }
            }
            return result;
        }

        @Override
        public void put(String principal, String encodedCredential) {
            if (principal == null || principal.isBlank() || encodedCredential == null) {
                return;
            }
            String trimmed = principal.trim();
            try {
                engine.put(cf, trimmed.getBytes(StandardCharsets.UTF_8), encodedCredential.getBytes(StandardCharsets.UTF_8));
                cache.put(trimmed, Optional.of(encodedCredential));
            } catch (RocksDBException exception) {
                throw new IllegalStateException("save built-in database user failed", exception);
            }
        }

        @Override
        public void delete(String principal) {
            if (principal == null || principal.isBlank()) {
                return;
            }
            String trimmed = principal.trim();
            try {
                engine.delete(cf, trimmed.getBytes(StandardCharsets.UTF_8));
                cache.remove(trimmed);
            } catch (RocksDBException exception) {
                throw new IllegalStateException("delete built-in database user failed", exception);
            }
        }

        @Override
        public void deleteAll() {
            try (RocksIterator iterator = engine.newIterator(cf)) {
                for (iterator.seekToFirst(); iterator.isValid(); iterator.next()) {
                    engine.delete(cf, iterator.key());
                }
                cache.clear();
            } catch (RocksDBException exception) {
                throw new IllegalStateException("delete all built-in database users failed", exception);
            }
        }
    }
}
