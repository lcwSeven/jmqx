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

package com.jmqx.broker.core;

import com.jmqx.acl.AclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.bridge.MessageBridge;
import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.broker.ratelimit.BrokerRateLimiter;
import com.jmqx.broker.retained.RetainedCommandReplicator;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.protocol.BrokerMessageHandler;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.router.global.GlobalSubscriptionRegistry;
import com.jmqx.rule.RuleEngine;
import com.jmqx.session.SessionRegistry;
import com.jmqx.session.SessionStateManager;
import com.jmqx.spi.BrokerHookRegistry;
import com.jmqx.spi.BrokerLifecycleHook;
import com.jmqx.store.mqueue.OfflineMQueueStore;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.session.PersistentSessionStore;
import com.jmqx.store.will.WillMessageStore;
import com.jmqx.trace.LogTraceManager;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttFixedHeader;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttSubscribeMessage;
import io.netty.handler.codec.mqtt.MqttUnsubscribeMessage;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Core MQTT message handler facade.
 *
 * <p>Wires broker runtime dependencies and dispatches incoming packets to focused
 * protocol processors ({@link ConnectProcessor}, {@link SubscriptionProcessor},
 * {@link PublishAndQosProcessor}, and {@link BrokerSessionCoordinator}).</p>
 */
public class MqttBrokerMessageHandler implements BrokerMessageHandler {
    private static final Logger LOG = Logger.getLogger(MqttBrokerMessageHandler.class.getName());
    private static final long RETAINED_RETRY_INTERVAL_MS = 2000L;

    private final SessionRegistry sessionRegistry;
    private final BrokerTimerWheel timerWheel;
    private final SessionStateManager sessionStateManager;
    private final BrokerInflightManager inflightManager;
    private final AsyncMetadataCommandSubmitter metadataCommandSubmitter;
    private final PublishRouter publishRouter;
    private final AdminReporter adminReporter;
    private final BrokerRateLimiter rateLimiter;
    private final ScheduledExecutorService maintenanceExecutor;
    private final VirtualThreadBulkheadExecutor connectAuthExecutor;
    private final VirtualThreadBulkheadExecutor publishAclExecutor;
    private final SecurityPipelineMetrics securityPipelineMetrics;
    private final AtomicBoolean draining = new AtomicBoolean(false);
    // Flipped by shutdown(); afterwards protocol callbacks are ignored instead of touching released state.
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private final BrokerSessionCoordinator sessionCoordinator;
    private final PublishAndQosProcessor publishAndQosProcessor;
    private final ConnectProcessor connectProcessor;
    private final SubscriptionProcessor subscriptionProcessor;
    private final BrokerHookRegistry hookRegistry;

    public MqttBrokerMessageHandler(
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        RetainedMessageStore retainedMessageStore,
        ClientAuthenticator clientAuthenticator,
        ClientBlacklist clientBlacklist,
        AclAuthorizer aclAuthorizer,
        SharedSubscriptionManager sharedSubscriptionManager,
        MessageBridge messageBridge,
        boolean bridgeEnabled,
        boolean retainedEnabled,
        Qos1InflightStore qos1InflightStore,
        Qos2InflightStore qos2InflightStore,
        WillMessageStore willMessageStore,
        int maxWillPayloadBytes,
        GlobalSubscriptionRegistry globalSubscriptionRegistry,
        String nodeId,
        MetadataCommandGateway metadataCommandGateway,
        ClusterMessageDispatcher clusterMessageDispatcher,
        AdminReporter adminReporter,
        String dashboardClusterId,
        String bridgeTopicFilters,
        int maxAllowedQos,
        boolean publishNoLocalEnabled,
        int maxSubscriptionsPerClient,
        BrokerRateLimitConfig rateLimitConfig
    ) {
        this.sessionRegistry = sessionRegistry;
        ClientBlacklist resolvedBlacklist = clientBlacklist == null ? ClientBlacklist.NOOP : clientBlacklist;
        SharedSubscriptionManager resolvedShared = sharedSubscriptionManager == null
            ? new SharedSubscriptionManager()
            : sharedSubscriptionManager;
        MessageBridge resolvedBridge = messageBridge == null ? MessageBridge.NOOP : messageBridge;
        WillMessageStore resolvedWillStore = willMessageStore == null ? WillMessageStore.NOOP : willMessageStore;
        this.timerWheel = new BrokerTimerWheel();
        this.sessionStateManager = new SessionStateManager(this.timerWheel);
        this.inflightManager = new BrokerInflightManager(qos1InflightStore, qos2InflightStore, LOG, this.timerWheel);
        this.inflightManager.bindSessionRegistry(this.sessionRegistry);
        String resolvedNodeId = (nodeId == null || nodeId.isBlank()) ? "node-1" : nodeId;
        MetadataCommandGateway nonNullGateway = Objects.requireNonNull(metadataCommandGateway, "metadataCommandGateway");
        this.metadataCommandSubmitter = new AsyncMetadataCommandSubmitter(nonNullGateway, LOG);
        ClusterMessageDispatcher nonNullDispatcher =
            Objects.requireNonNull(clusterMessageDispatcher, "clusterMessageDispatcher");
        this.adminReporter = adminReporter == null ? AdminReporter.NOOP : adminReporter;
        String resolvedClusterId = (dashboardClusterId == null || dashboardClusterId.isBlank())
            ? "default"
            : dashboardClusterId.trim();
        int normalizedMaxAllowedQos = MqttProtocolSupport.normalizeQos(maxAllowedQos);
        this.publishRouter = new PublishRouter(
            this.sessionRegistry,
            subscriptionRegistry,
            globalSubscriptionRegistry,
            resolvedShared,
            this.inflightManager,
            nonNullDispatcher,
            resolvedNodeId,
            normalizedMaxAllowedQos,
            publishNoLocalEnabled,
            this.sessionStateManager,
            LOG
        );
        this.inflightManager.setInflightSlotFreedListener(this::drainQueuedMessagesLater);
        this.rateLimiter = new BrokerRateLimiter(rateLimitConfig);
        RetainedCommandReplicator retainedCommandReplicator =
            new RetainedCommandReplicator(this.metadataCommandSubmitter, resolvedNodeId, LOG);
        this.maintenanceExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "jmqx-maintenance");
            thread.setDaemon(true);
            return thread;
        });
        this.connectAuthExecutor = new VirtualThreadBulkheadExecutor("jmqx-connect-auth", 256, 2048, 100L);
        this.publishAclExecutor = new VirtualThreadBulkheadExecutor("jmqx-publish-acl", 512, 4096, 100L);
        this.securityPipelineMetrics = new SecurityPipelineMetrics(LOG);
        this.hookRegistry = BrokerHookRegistry.loadFromServiceLoader();

        AtomicReference<PublishAndQosProcessor> publishProcessorRef = new AtomicReference<>();
        MqttProtocolSupport.InternalPublishCallback deferredPublish =
            (sourceClientId, topic, payload, qos, retain, expireAtMs, props) -> {
                PublishAndQosProcessor processor = publishProcessorRef.get();
                if (processor != null) {
                    processor.publishInternal(sourceClientId, topic, payload, qos, retain, expireAtMs, props);
                }
            };

        BrokerEventPublisher eventPublisher = new BrokerEventPublisher(
            this.publishRouter,
            resolvedClusterId,
            resolvedNodeId,
            topic -> {
                PublishAndQosProcessor processor = publishProcessorRef.get();
                return processor != null && processor.shouldBridgeTopic(topic);
            }
        );
        this.sessionCoordinator = new BrokerSessionCoordinator(
            this.sessionRegistry,
            subscriptionRegistry,
            resolvedShared,
            this.sessionStateManager,
            this.inflightManager,
            clientAuthenticator,
            resolvedWillStore,
            globalSubscriptionRegistry,
            this.metadataCommandSubmitter,
            eventPublisher,
            this.adminReporter,
            this.maintenanceExecutor,
            resolvedNodeId,
            this.closed,
            deferredPublish,
            this.hookRegistry,
            LOG
        );
        this.publishAndQosProcessor = new PublishAndQosProcessor(
            this.sessionRegistry,
            retainedMessageStore,
            retainedCommandReplicator,
            this.publishRouter,
            this.inflightManager,
            aclAuthorizer,
            resolvedBridge,
            bridgeEnabled,
            bridgeTopicFilters,
            retainedEnabled,
            normalizedMaxAllowedQos,
            this.rateLimiter,
            this.publishAclExecutor,
            this.securityPipelineMetrics,
            this.sessionCoordinator,
            this.closed,
            this.hookRegistry,
            LOG
        );
        publishProcessorRef.set(this.publishAndQosProcessor);

        int resolvedMaxWillBytes = maxWillPayloadBytes <= 0 ? 1024 * 1024 : maxWillPayloadBytes;
        this.connectProcessor = new ConnectProcessor(
            this.sessionRegistry,
            this.sessionStateManager,
            this.inflightManager,
            this.publishRouter,
            clientAuthenticator,
            resolvedBlacklist,
            aclAuthorizer,
            this.rateLimiter,
            eventPublisher,
            this.adminReporter,
            this.connectAuthExecutor,
            this.publishAclExecutor,
            this.securityPipelineMetrics,
            this.sessionCoordinator,
            this.publishAndQosProcessor::publishInternal,
            this.draining,
            resolvedNodeId,
            normalizedMaxAllowedQos,
            retainedEnabled,
            resolvedMaxWillBytes,
            this.hookRegistry,
            LOG
        );
        this.subscriptionProcessor = new SubscriptionProcessor(
            this.sessionRegistry,
            subscriptionRegistry,
            resolvedShared,
            this.sessionStateManager,
            retainedMessageStore,
            this.publishRouter,
            aclAuthorizer,
            this.publishAclExecutor,
            this.sessionCoordinator,
            normalizedMaxAllowedQos,
            Math.max(1, maxSubscriptionsPerClient),
            retainedEnabled,
            LOG
        );

        this.maintenanceExecutor.scheduleAtFixedRate(
            this::runPeriodicMaintenance,
            RETAINED_RETRY_INTERVAL_MS,
            RETAINED_RETRY_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        );
    }

    public void updateBridgeSettings(boolean enabled, String rawTopicFilters) {
        publishAndQosProcessor.updateBridgeSettings(enabled, rawTopicFilters);
    }

    public void setRuleEngine(RuleEngine ruleEngine) {
        publishAndQosProcessor.setRuleEngine(ruleEngine);
    }

    public void setLogTraceManager(LogTraceManager logTraceManager) {
        sessionCoordinator.setLogTraceManager(logTraceManager);
        publishRouter.setLogTraceManager(logTraceManager);
    }

    public void setOfflineMQueueStore(OfflineMQueueStore offlineMQueueStore) {
        sessionStateManager.setOfflineMQueueStore(offlineMQueueStore);
    }

    public void setPersistentSessionStore(PersistentSessionStore persistentSessionStore) {
        sessionCoordinator.setPersistentSessionStore(persistentSessionStore);
    }

    public void setPersistentSessionExpirySeconds(long seconds) {
        sessionCoordinator.setPersistentSessionExpirySeconds(seconds);
    }

    public void setDraining(boolean draining) {
        this.draining.set(draining);
    }

    public boolean isDraining() {
        return draining.get();
    }

    public void publishRuleRepublish(String topic, byte[] payload, int qos, boolean retain) {
        publishAndQosProcessor.publishRuleRepublish(topic, payload, qos, retain);
    }

    /** Publishes an internal system topic, mainly for dashboard and control-plane consumers. */
    public void publishSystemTopic(String topic, byte[] payload) {
        publishAndQosProcessor.publishSystemTopic(topic, payload);
    }

    /**
     * Cluster entrypoint for messages already dispatched by another node.
     * Remote deliveries only fan out to local subscribers to prevent routing loops.
     */
    public void onClusterPublish(String topic, byte[] payload, int publishQos, boolean includeNormal, Set<String> sharedGroups) {
        publishAndQosProcessor.onClusterPublish(topic, payload, publishQos, includeNormal, sharedGroups);
    }

    public SecurityPipelineMetrics.Snapshot securityPipelineMetricsSnapshot() {
        return securityPipelineMetrics.snapshot();
    }

    public PublishRouter publishRouter() {
        return publishRouter;
    }

    public BrokerInflightManager inflightManager() {
        return inflightManager;
    }

    public BrokerHookRegistry hookRegistry() {
        return hookRegistry;
    }

    public void addLifecycleHook(BrokerLifecycleHook hook) {
        hookRegistry.register(hook);
    }

    /**
     * Re-announces every topic filter that still has a local subscriber to the cluster route table
     * after a metadata RESET.
     */
    public void reregisterGlobalRoutes() {
        sessionCoordinator.reregisterGlobalRoutes();
    }

    @Override
    public void onMessage(ChannelHandlerContext ctx, MqttMessage message) {
        if (closed.get()) {
            ctx.close();
            return;
        }
        if (message.decoderResult().isFailure()) {
            LOG.warning(() -> "[PROTO] decode failed, remote=" + ctx.channel().remoteAddress());
            ctx.close();
            return;
        }
        MqttMessageType messageType = message.fixedHeader().messageType();
        if (MqttProtocolSupport.shouldRejectWhileConnectPending(ctx.channel(), messageType)) {
            LOG.warning(() -> "[CONNECT] closing connection because protocol message arrived before CONNACK, remote="
                + ctx.channel().remoteAddress() + ", messageType=" + messageType);
            ctx.close();
            return;
        }
        switch (messageType) {
            case CONNECT -> connectProcessor.handleConnect(ctx, (MqttConnectMessage) message);
            case SUBSCRIBE -> subscriptionProcessor.handleSubscribe(ctx, (MqttSubscribeMessage) message);
            case UNSUBSCRIBE -> subscriptionProcessor.handleUnsubscribe(ctx, (MqttUnsubscribeMessage) message);
            case PUBLISH -> publishAndQosProcessor.handlePublish(ctx, (MqttPublishMessage) message);
            case PUBACK -> publishAndQosProcessor.handlePubAck(ctx, message);
            case PUBREC -> publishAndQosProcessor.handlePubRec(ctx, message);
            case PUBREL -> publishAndQosProcessor.handlePubRel(ctx, message);
            case PUBCOMP -> publishAndQosProcessor.handlePubComp(ctx, message);
            case PINGREQ -> {
                LOG.fine(() -> "[PING] clientId=" + MqttProtocolSupport.currentClientId(ctx.channel()));
                ctx.writeAndFlush(new MqttMessage(
                    new MqttFixedHeader(MqttMessageType.PINGRESP, false, MqttQoS.AT_MOST_ONCE, false, 0)
                ));
            }
            case DISCONNECT -> sessionCoordinator.handleDisconnectPacket(ctx, message);
            default -> {
            }
        }
    }

    @Override
    public void onWritabilityChanged(Channel channel) {
        if (!channel.isWritable() || closed.get()) {
            return;
        }
        String clientId = channel.attr(MqttProtocolSupport.CLIENT_ID).get();
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        drainQueuedMessagesLater(clientId);
    }

    @Override
    public void onDisconnect(Channel channel) {
        sessionCoordinator.onDisconnect(channel);
    }

    /**
     * Releases the handler's executors and timers. Callers must stop network endpoints before
     * invoking this; any callback arriving afterwards is dropped by the {@code closed} guard.
     */
    public void shutdown() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        adminReporter.shutdown();
        metadataCommandSubmitter.shutdown();
        connectAuthExecutor.shutdown();
        publishAclExecutor.shutdown();
        maintenanceExecutor.shutdown();
        try {
            if (!maintenanceExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                maintenanceExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            maintenanceExecutor.shutdownNow();
        } finally {
            hookRegistry.close();
            inflightManager.close();
            timerWheel.stop();
        }
    }

    private void drainQueuedMessagesLater(String clientId) {
        if (!sessionStateManager.hasQueuedMessages(clientId)) {
            return;
        }
        sessionRegistry.get(clientId).ifPresent(session -> {
            Channel ch = session.channel();
            if (ch != null && ch.isActive()) {
                ch.eventLoop().execute(() -> publishRouter.drainQueuedMessages(clientId, ch));
            }
        });
    }

    private void runPeriodicMaintenance() {
        try {
            inflightManager.retryInflight(sessionRegistry);
        } catch (Exception exception) {
            LOG.warning("[INFLIGHT] retry task failed: " + exception.getMessage());
        }
        try {
            metadataCommandSubmitter.triggerDueRetries();
        } catch (Exception exception) {
            LOG.warning("[CLUSTER] metadata pending command retry task failed: " + exception.getMessage());
        }
        try {
            rateLimiter.cleanupIfDue(System.currentTimeMillis());
        } catch (Exception exception) {
            LOG.warning("[RATE_LIMIT] cleanup task failed: " + exception.getMessage());
        }
    }
}
