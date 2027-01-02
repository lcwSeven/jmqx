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

import com.jmqx.acl.ReloadableAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.admin.embedded.AdminApiV2Router;
import com.jmqx.admin.embedded.AdminAuthRuntime;
import com.jmqx.admin.embedded.AdminPanelServer;
import com.jmqx.admin.embedded.AdminStateRepository;
import com.jmqx.admin.embedded.BuiltInDatabaseUserService;
import com.jmqx.admin.embedded.EmbeddedAdminStateStore;
import com.jmqx.auth.ReloadableAuthProvider;
import com.jmqx.bridge.MessageBridge;
import com.jmqx.bridge.ReloadableMessageBridge;
import com.jmqx.broker.core.AsyncClusterMessageDispatcher;
import com.jmqx.broker.core.ClusterMessageDispatcher;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.cluster.MetadataReplicator;
import com.jmqx.cluster.membership.ClusterMembershipHeartbeatService;
import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.cluster.netty.NettyClusterMessageTransport;
import com.jmqx.cluster.netty.NettyMetadataReplicantSyncClient;
import com.jmqx.common.BrokerProperties;
import com.jmqx.common.logging.Loggers;
import com.jmqx.common.logging.LoggingBootstrap;
import com.jmqx.config.JmqxConfig;
import com.jmqx.observability.BrokerMetricsRegistry;
import com.jmqx.observability.GracefulDrainController;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.RuntimeClientBlacklist;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.rule.DeclarativeRuleLoader;
import com.jmqx.rule.RocksDbRuleStore;
import com.jmqx.rule.RuleEngine;
import com.jmqx.store.async.SharedAsyncStoreExecutor;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.rocksdb.RocksDbOfflineMQueueStore;
import com.jmqx.store.rocksdb.RocksDbPersistentSessionStore;
import com.jmqx.store.rocksdb.StorageDurabilityMode;
import com.jmqx.store.rocksdb.UnifiedRocksDbEngine;
import com.jmqx.store.will.WillMessageStore;
import com.jmqx.trace.LogTraceManager;
import com.jmqx.transport.ConnectionMetrics;
import com.jmqx.transport.NettyMqttEndpointServer;
import com.jmqx.transport.NettyTransportSupport;
import io.netty.channel.EventLoopGroup;
import org.slf4j.Logger;

import java.util.Objects;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Application bootstrap entry that orchestrates staged broker startup:
 * configuration loading, stores, security/bridge runtimes, cluster metadata,
 * broker handler, admin control plane, and network endpoints.
 */
public class JmqxApplication {
    private static final Logger LOG = Loggers.getLogger(JmqxApplication.class);
    private static final long EVENT_LOOP_SHUTDOWN_TIMEOUT_SECONDS = 15L;
    /** Client id prefix of the admin console's live-data MQTT connection. */
    public static final String DASHBOARD_CLIENT_ID_PREFIX = "admin-";

    public static void main(String[] args) throws InterruptedException {
        LoggingBootstrap.initialize();
        BrokerStartupContext.StartupContext context = BrokerStartupContext.load(JmqxConfig.loadDefault());
        RuntimeComponents runtimeComponents = startRuntime(context);
        ShutdownCoordinator.register(runtimeComponents);
        BrokerStartupContext.printStartupSummary(LOG, context);
        Thread.currentThread().join();
    }

    private static RuntimeComponents startRuntime(BrokerStartupContext.StartupContext context) throws InterruptedException {
        RuntimeStores stores = BrokerControlPlaneBootstrap.buildRuntimeStores(LOG, context);
        SharedSubscriptionManager sharedSubscriptionManager = new SharedSubscriptionManager(
            context.sharedMaxSubscribers(),
            context.sharedSlowThreshold()
        );
        SecurityRuntime securityRuntime = BrokerControlPlaneBootstrap.buildSecurityRuntime(LOG, context);
        BridgeRuntime bridgeRuntime = BrokerControlPlaneBootstrap.buildBridgeRuntime(
            context, securityRuntime.adminStateRepository()
        );
        ClusterMembershipRegistry membershipRegistry = new ClusterMembershipRegistry();
        MetadataRuntime metadataRuntime = BrokerClusterBootstrap.startMetadataRuntime(
            context, stores.retainedMessageStore(), securityRuntime, bridgeRuntime, membershipRegistry
        );
        ClusterDispatchRuntime clusterDispatchRuntime = BrokerClusterBootstrap.buildClusterDispatchRuntime(context);
        ClusterMembershipHeartbeatService membershipHeartbeat = BrokerClusterBootstrap.startMembershipHeartbeat(
            context, membershipRegistry, metadataRuntime, clusterDispatchRuntime
        );
        ConnectionMetrics connectionMetrics = new ConnectionMetrics();
        String localNodeId = context.clusterRoleProvider().nodeId();
        AdminReporter adminReporter = BrokerControlPlaneBootstrap.buildAdminReporter(
            context.adminSyncSettings(),
            securityRuntime.adminAuthRuntime(),
            localNodeId,
            context.sessionRegistry(),
            connectionMetrics
        );
        MqttBrokerMessageHandler brokerMessageHandler = buildBrokerMessageHandler(
            context, stores, sharedSubscriptionManager, securityRuntime, bridgeRuntime,
            metadataRuntime, clusterDispatchRuntime.dispatcher(), adminReporter
        );
        RuleEngine ruleEngine = new RuleEngine();
        brokerMessageHandler.setRuleEngine(ruleEngine);
        LogTraceManager logTraceManager = new LogTraceManager();
        brokerMessageHandler.setLogTraceManager(logTraceManager);
        if (context.storageDurabilityMode() != StorageDurabilityMode.MEMORY_FIRST) {
            brokerMessageHandler.setOfflineMQueueStore(new RocksDbOfflineMQueueStore(stores.unifiedRocksDbEngine()));
            brokerMessageHandler.setPersistentSessionStore(new RocksDbPersistentSessionStore(stores.unifiedRocksDbEngine()));
        }
        bridgeRuntime.brokerMessageHandlerRef().set(brokerMessageHandler);
        if (metadataRuntime.replicator() instanceof NettyMetadataReplicantSyncClient syncClient) {
            syncClient.setAfterResetAction(brokerMessageHandler::reregisterGlobalRoutes);
        }
        adminReporter.setSecurityMetricsSupplier(() -> {
            MqttBrokerMessageHandler current = bridgeRuntime.brokerMessageHandlerRef().get();
            return current == null ? null : current.securityPipelineMetricsSnapshot();
        });
        BrokerConfigApplier.applyRuntimeBridgeConfig(
            context.bridgeProperties(),
            bridgeRuntime.messageBridge(),
            brokerMessageHandler,
            bridgeRuntime.initialBridgeConfig()
        );
        clusterDispatchRuntime.transport().setMessageConsumer(brokerMessageHandler::onClusterPublish);
        clusterDispatchRuntime.transport().start();
        ScheduledExecutorService dashboardPublisher = BrokerControlPlaneBootstrap.startDashboardPublisher(
            brokerMessageHandler,
            localNodeId,
            context.clusterRoleProvider().role().name(),
            context.adminSyncSettings().clusterId(),
            context.adminSyncSettings().nodeIp(),
            context.sessionRegistry(),
            connectionMetrics,
            context.adminSyncSettings().dashboardPublishIntervalMs()
        );
        AdminPanelServer adminPanelServer = BrokerControlPlaneBootstrap.buildAdminPanelServer(
            context, securityRuntime, bridgeRuntime, metadataRuntime, connectionMetrics, brokerMessageHandler
        );
        GracefulDrainController drainController = new GracefulDrainController(
            context.sessionRegistry(), brokerMessageHandler, membershipHeartbeat
        );
        BrokerMetricsRegistry metricsRegistry = new BrokerMetricsRegistry(
            localNodeId,
            context.clusterRoleProvider().role().name(),
            connectionMetrics,
            context.sessionRegistry(),
            stores.retainedMessageStore(),
            brokerMessageHandler::securityPipelineMetricsSnapshot,
            membershipRegistry,
            ruleEngine,
            drainController
        );
        metricsRegistry.registerDeliveryLossCounters(
            brokerMessageHandler.publishRouter()::qos0DroppedNotWritable,
            brokerMessageHandler.inflightManager()::inflightAbandonedAfterRetries,
            NettyClusterMessageTransport::framesDroppedSlowPeerTotal
        );
        RocksDbRuleStore ruleStore = new RocksDbRuleStore(stores.unifiedRocksDbEngine());
        AdminApiV2Router apiV2Router = new AdminApiV2Router(
            localNodeId,
            context.clusterRoleProvider().role().name(),
            BrokerStartupContext.resolveLocalNodeIp(),
            connectionMetrics,
            context.sessionRegistry(),
            membershipRegistry,
            ruleEngine,
            brokerMessageHandler,
            drainController,
            ruleStore
        );
        apiV2Router.setSubscriptionRegistry(context.subscriptionRegistry());
        apiV2Router.setRetainedMessageStore(stores.retainedMessageStore());
        apiV2Router.setLogTraceManager(logTraceManager);
        apiV2Router.setWebsocketEndpoint(
            context.brokerProperties().getWebsocketPort(),
            context.brokerProperties().getWebsocketPath()
        );
        int loadedRules = apiV2Router.loadPersistedRules();
        if (loadedRules > 0) {
            LOG.info("Loaded {} persisted SQL rule(s) from unified RocksDB cf_admin", loadedRules);
        }
        int declarativeRules = apiV2Router.loadDeclarativeRules(DeclarativeRuleLoader.loadDefault());
        if (declarativeRules > 0) {
            LOG.info("Loaded {} declarative SQL rule(s) from rules.yaml", declarativeRules);
        }
        metadataRuntime.commandApplier().setAdminRuleCommandHandler((ignoredNodeId, command) -> {
            if ("upsert".equals(command.operation())) {
                apiV2Router.applyReplicatedRuleUpsert(command.key(), command.value());
            } else if ("delete".equals(command.operation())) {
                apiV2Router.applyReplicatedRuleDelete(command.key());
            }
        });
        apiV2Router.setRuleReplicationGateway(new AdminApiV2Router.RuleReplicationGateway() {
            @Override
            public void upsertRule(String ruleId, String rawRuleJson) {
                metadataRuntime.gateway().submit(new MetadataCommand(
                    ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", ruleId, rawRuleJson, localNodeId
                ));
            }

            @Override
            public void deleteRule(String ruleId) {
                metadataRuntime.gateway().submit(new MetadataCommand(
                    ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "delete", ruleId, "", localNodeId
                ));
            }
        });
        if (clusterDispatchRuntime.dispatcher() instanceof AsyncClusterMessageDispatcher asyncClusterDispatcher) {
            metricsRegistry.bindClusterForwardMetrics(() -> new BrokerMetricsRegistry.ClusterForwardMetricsSnapshot(
                asyncClusterDispatcher.dispatchedCount(),
                asyncClusterDispatcher.droppedCount(),
                asyncClusterDispatcher.queueSize()
            ));
        }
        metricsRegistry.bindRaftSnapshotMetrics(metadataRuntime.snapshotMetricsSupplier());
        adminPanelServer.setMetricsRegistry(metricsRegistry);
        adminPanelServer.setDrainController(drainController);
        adminPanelServer.setApiV2Router(apiV2Router);
        EndpointServers endpointServers = startEndpointServers(
            context.brokerProperties(), brokerMessageHandler, connectionMetrics
        );
        adminPanelServer.setEndpointsReady(true);
        return new RuntimeComponents(
            context,
            metadataRuntime,
            clusterDispatchRuntime.transport(),
            clusterDispatchRuntime.dispatcherCloser(),
            stores.sharedAsyncStoreExecutor(),
            securityRuntime.authProvider(),
            brokerMessageHandler,
            stores.retainedMessageStore(),
            stores.willMessageStore(),
            stores.unifiedRocksDbEngine(),
            context.authProperties().getBuiltInDatabasePath(),
            bridgeRuntime.messageBridge(),
            endpointServers,
            dashboardPublisher,
            adminPanelServer,
            membershipHeartbeat,
            ruleEngine,
            metricsRegistry
        );
    }

    private static MqttBrokerMessageHandler buildBrokerMessageHandler(
        BrokerStartupContext.StartupContext context,
        RuntimeStores stores,
        SharedSubscriptionManager sharedSubscriptionManager,
        SecurityRuntime securityRuntime,
        BridgeRuntime bridgeRuntime,
        MetadataRuntime metadataRuntime,
        ClusterMessageDispatcher clusterMessageDispatcher,
        AdminReporter adminReporter
    ) {
        MqttBrokerMessageHandler handler = new MqttBrokerMessageHandler(
            context.sessionRegistry(),
            context.subscriptionRegistry(),
            stores.retainedMessageStore(),
            securityRuntime.clientAuthenticator(),
            securityRuntime.clientBlacklist(),
            securityRuntime.aclAuthorizer(),
            sharedSubscriptionManager,
            bridgeRuntime.messageBridge(),
            bridgeRuntime.initialBridgeConfig().enabled(),
            context.retainedStoreProperties().isRetainedEnabled(),
            stores.qos1InflightStore(),
            stores.qos2InflightStore(),
            stores.willMessageStore(),
            context.brokerProperties().getMaxWillPayloadBytes(),
            context.globalSubscriptionRegistry(),
            context.clusterRoleProvider().nodeId(),
            metadataRuntime.gateway(),
            clusterMessageDispatcher,
            adminReporter,
            context.adminSyncSettings().clusterId(),
            context.bridgeProperties().getTopicFilters(),
            context.brokerProperties().getMaxQos(),
            context.brokerProperties().isPublishNoLocalEnabled(),
            context.brokerProperties().getMaxSubscriptionsPerClient(),
            BrokerRateLimitConfig.of(
                context.brokerProperties().isRateLimitClientIdEnabled(),
                context.brokerProperties().getRateLimitClientIdPerSecond(),
                context.brokerProperties().isRateLimitIpEnabled(),
                context.brokerProperties().getRateLimitIpPerSecond(),
                context.brokerProperties().getRateLimitPublishStrategy(),
                context.brokerProperties().isRateLimitConnectEnabled(),
                context.brokerProperties().getRateLimitConnectGlobalPerSecond(),
                context.brokerProperties().getRateLimitConnectIpPerSecond(),
                context.brokerProperties().getRateLimitConnectStrategy(),
                context.brokerProperties().getRateLimitCleanupIntervalSeconds(),
                context.brokerProperties().getRateLimitIdleSeconds()
            )
        );
        handler.setPersistentSessionExpirySeconds(context.brokerProperties().getPersistentSessionExpirySeconds());
        return handler;
    }

    private static EndpointServers startEndpointServers(
        BrokerProperties brokerProperties,
        MqttBrokerMessageHandler brokerMessageHandler,
        ConnectionMetrics connectionMetrics
    ) throws InterruptedException {
        NettyTransportSupport.TransportMode transportMode = NettyTransportSupport.resolveMode();
        EventLoopGroup sharedBossGroup = NettyTransportSupport.newEventLoopGroup(
            transportMode, brokerProperties.getBossThreads(), "jmqx-boss"
        );
        EventLoopGroup sharedWorkerGroup = NettyTransportSupport.newEventLoopGroup(
            transportMode, Math.max(brokerProperties.getWorkerThreads(), 0), "jmqx-io"
        );
        try {
            NettyMqttEndpointServer mqttServer = new NettyMqttEndpointServer(
                brokerProperties, brokerMessageHandler, connectionMetrics,
                new NettyMqttEndpointServer.EndpointSpec(
                    true, brokerProperties.getHost(), brokerProperties.getPort(), false, false, null, "mqtt", "MQTT"
                ),
                sharedBossGroup, sharedWorkerGroup
            );
            mqttServer.start();
            NettyMqttEndpointServer mqttTlsServer = new NettyMqttEndpointServer(
                brokerProperties, brokerMessageHandler, connectionMetrics,
                new NettyMqttEndpointServer.EndpointSpec(
                    brokerProperties.isMqttsEnabled(), brokerProperties.getMqttsHost(), brokerProperties.getMqttsPort(),
                    true, false, null, "mqtts", "MQTTS"
                ),
                sharedBossGroup, sharedWorkerGroup
            );
            mqttTlsServer.start();
            NettyMqttEndpointServer mqttWebSocketServer = new NettyMqttEndpointServer(
                brokerProperties, brokerMessageHandler, connectionMetrics,
                new NettyMqttEndpointServer.EndpointSpec(
                    brokerProperties.isWebsocketEnabled(), brokerProperties.getWebsocketHost(), brokerProperties.getWebsocketPort(),
                    false, true, brokerProperties.getWebsocketPath(), "websocket", "WS"
                ),
                sharedBossGroup, sharedWorkerGroup
            );
            mqttWebSocketServer.start();
            NettyMqttEndpointServer mqttWssServer = new NettyMqttEndpointServer(
                brokerProperties, brokerMessageHandler, connectionMetrics,
                new NettyMqttEndpointServer.EndpointSpec(
                    brokerProperties.isWssEnabled(), brokerProperties.getWssHost(), brokerProperties.getWssPort(),
                    true, true, brokerProperties.getWssPath(), "wss", "WSS"
                ),
                sharedBossGroup, sharedWorkerGroup
            );
            mqttWssServer.start();
            return new EndpointServers(
                mqttServer, mqttTlsServer, mqttWebSocketServer, mqttWssServer, sharedBossGroup, sharedWorkerGroup
            );
        } catch (Throwable throwable) {
            sharedWorkerGroup.shutdownGracefully();
            sharedBossGroup.shutdownGracefully();
            throw throwable;
        }
    }

    /**
     * True when the configured password is blank or the factory default AND the operator did not
     * set it explicitly via the JVM system property.
     */
    static boolean isWellKnownDefaultPassword(String configuredPassword) {
        if (System.getProperty("jmqx.admin.auth.password") != null) {
            return false;
        }
        return configuredPassword == null || configuredPassword.isBlank()
            || AdminAuthRuntime.DEFAULT_PASSWORD.equals(configuredPassword.trim());
    }

    static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception ignored) {
            // Shutdown isolates individual close failures.
        }
    }

    record EndpointServers(
        NettyMqttEndpointServer mqttServer,
        NettyMqttEndpointServer mqttTlsServer,
        NettyMqttEndpointServer mqttWebSocketServer,
        NettyMqttEndpointServer mqttWssServer,
        EventLoopGroup sharedBossGroup,
        EventLoopGroup sharedWorkerGroup
    ) {
        void stopAll() {
            mqttWssServer.stop();
            mqttWebSocketServer.stop();
            mqttTlsServer.stop();
            mqttServer.stop();
            if (sharedWorkerGroup != null) {
                awaitEventLoopTermination("worker", sharedWorkerGroup.shutdownGracefully(
                    0L, EVENT_LOOP_SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            if (sharedBossGroup != null) {
                awaitEventLoopTermination("boss", sharedBossGroup.shutdownGracefully(
                    0L, EVENT_LOOP_SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        }

        private static void awaitEventLoopTermination(String group, Future<?> termination) {
            try {
                termination.get(EVENT_LOOP_SHUTDOWN_TIMEOUT_SECONDS + 5L, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (Exception exception) {
                LOG.warn("Shared {} event loop group did not terminate cleanly: {}", group, exception.toString());
            }
        }
    }

    record RuntimeComponents(
        BrokerStartupContext.StartupContext startupContext,
        MetadataRuntime metadataRuntime,
        NettyClusterMessageTransport clusterMessageTransport,
        AutoCloseable clusterMessageDispatcherCloser,
        AutoCloseable storageAsyncExecutorCloser,
        ReloadableAuthProvider authProvider,
        MqttBrokerMessageHandler brokerMessageHandler,
        RetainedMessageStore retainedMessageStore,
        WillMessageStore willMessageStore,
        UnifiedRocksDbEngine unifiedRocksDbEngine,
        String builtInAuthDbPath,
        MessageBridge messageBridge,
        EndpointServers endpointServers,
        ScheduledExecutorService dashboardPublisher,
        AdminPanelServer adminPanelServer,
        ClusterMembershipHeartbeatService membershipHeartbeatService,
        RuleEngine ruleEngine,
        BrokerMetricsRegistry metricsRegistry
    ) {
    }

    record MetadataRuntime(
        MetadataCommandGateway gateway,
        MetadataReplicator replicator,
        ClusterMetadataCommandApplier commandApplier,
        Consumer<String> nodeDownHandler,
        java.util.function.Supplier<com.jmqx.cluster.consensus.ConsensusSnapshotMetrics> snapshotMetricsSupplier
    ) {
        MetadataRuntime {
            gateway = Objects.requireNonNull(gateway, "gateway");
            replicator = Objects.requireNonNull(replicator, "replicator");
            commandApplier = Objects.requireNonNull(commandApplier, "commandApplier");
            snapshotMetricsSupplier = snapshotMetricsSupplier == null
                ? () -> com.jmqx.cluster.consensus.ConsensusSnapshotMetrics.EMPTY
                : snapshotMetricsSupplier;
        }
    }

    record RuntimeStores(
        UnifiedRocksDbEngine unifiedRocksDbEngine,
        RetainedMessageStore retainedMessageStore,
        SharedAsyncStoreExecutor sharedAsyncStoreExecutor,
        Qos1InflightStore qos1InflightStore,
        Qos2InflightStore qos2InflightStore,
        WillMessageStore willMessageStore
    ) {
    }

    record SecurityRuntime(
        AdminStateRepository adminStateRepository,
        EmbeddedAdminStateStore.SecurityConfig initialSecurityConfig,
        ReloadableAuthProvider authProvider,
        ReloadableAclAuthorizer aclAuthorizer,
        AdminAuthRuntime adminAuthRuntime,
        RuntimeClientBlacklist clientBlacklist,
        ClientAuthenticator clientAuthenticator,
        BuiltInDatabaseUserService builtInDatabaseUserService
    ) {
    }

    record BridgeRuntime(
        ReloadableMessageBridge messageBridge,
        EmbeddedAdminStateStore.BridgeConfig initialBridgeConfig,
        AtomicReference<MqttBrokerMessageHandler> brokerMessageHandlerRef
    ) {
    }

    record ClusterDispatchRuntime(
        NettyClusterMessageTransport transport,
        ClusterMessageDispatcher dispatcher,
        AutoCloseable dispatcherCloser
    ) {
    }
}
