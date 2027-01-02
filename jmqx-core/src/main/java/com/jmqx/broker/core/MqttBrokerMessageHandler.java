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

import com.jmqx.acl.AclAction;
import com.jmqx.acl.AclAuthorizer;
import com.jmqx.acl.AclDecision;
import com.jmqx.acl.AclRequest;
import com.jmqx.admin.AdminReporter;
import com.jmqx.bridge.BridgeMessage;
import com.jmqx.bridge.MessageBridge;
import com.jmqx.broker.protocol.MqttPacketFactory;
import com.jmqx.broker.protocol.TopicAliasTable;
import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.broker.qos.InboundQos2Publish;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.broker.ratelimit.BrokerRateLimiter;
import com.jmqx.broker.retained.RetainedCommandReplicator;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.common.SharedSubscription;
import com.jmqx.common.TopicFilterValidator;
import com.jmqx.common.TopicMatcher;
import com.jmqx.protocol.AuthDecision;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.BrokerMessageHandler;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.SubscriptionOptions;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.router.global.GlobalSubscriptionRegistry;
import com.jmqx.rule.RuleEngine;
import com.jmqx.rule.RuleMessage;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.session.SessionState;
import com.jmqx.session.SessionStateManager;
import com.jmqx.store.mqueue.OfflineMQueueStore;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.session.PersistentSessionStore;
import com.jmqx.store.will.WillMessageStore;
import com.jmqx.trace.LogTraceManager;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttFixedHeader;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageIdVariableHeader;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttReasonCodeAndPropertiesVariableHeader;
import io.netty.handler.codec.mqtt.MqttSubAckMessage;
import io.netty.handler.codec.mqtt.MqttSubAckPayload;
import io.netty.handler.codec.mqtt.MqttSubscribeMessage;
import io.netty.handler.codec.mqtt.MqttSubscriptionOption;
import io.netty.handler.codec.mqtt.MqttTopicSubscription;
import io.netty.handler.codec.mqtt.MqttUnsubscribeMessage;
import io.netty.handler.codec.mqtt.MqttVersion;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.AttributeKey;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Core MQTT message handler.
 *
 * <p>This class owns the broker hot path for CONNECT, SUBSCRIBE, PUBLISH, inflight
 * state transitions, routing, and a small amount of cluster synchronization glue.
 * The implementation intentionally keeps the protocol flow explicit so each stage
 * can be read from top to bottom.</p>
 */
public class MqttBrokerMessageHandler implements BrokerMessageHandler {
    private static final Logger LOG = Logger.getLogger(MqttBrokerMessageHandler.class.getName());
    private static final AttributeKey<String> CLIENT_ID = AttributeKey.valueOf("jmqx.clientId");
    private static final AttributeKey<Boolean> CLEAN_START = AttributeKey.valueOf("jmqx.cleanStart");
    private static final AttributeKey<String> WS_USERNAME = AttributeKey.valueOf("jmqx.ws.username");
    private static final AttributeKey<String> CONNECTION_TYPE = AttributeKey.valueOf("jmqx.connectionType");
    private static final AttributeKey<Boolean> GRACEFUL_DISCONNECT = AttributeKey.valueOf("jmqx.gracefulDisconnect");
    private static final AttributeKey<WillMessage> WILL_MESSAGE = AttributeKey.valueOf("jmqx.willMessage");
    private static final AttributeKey<Boolean> CONNECT_IN_PROGRESS = AttributeKey.valueOf("jmqx.connectInProgress");
    private static final AttributeKey<TopicAliasTable> TOPIC_ALIAS_TABLE = AttributeKey.valueOf("jmqx.topicAliasTable");
    private static final AttributeKey<ChannelTaskSequencer> PUBLISH_TASK_SEQUENCER =
        AttributeKey.valueOf("jmqx.publishTaskSequencer");
    // Guards the disconnect cleanup so it runs exactly once per channel even if both
    // exceptionCaught and channelInactive report the same connection.
    private static final AttributeKey<AtomicBoolean> DISCONNECT_HANDLED =
        AttributeKey.valueOf("jmqx.disconnectHandled");

    private static final int DEFAULT_TOPIC_ALIAS_MAXIMUM = 64;
    private static final byte DISCONNECT_WITH_WILL_REASON_CODE = 0x04;
    /** MQTT 5.0 reason code "Packet Identifier not found" for PUBCOMP. */
    private static final byte PACKET_IDENTIFIER_NOT_FOUND = (byte) 0x92;
    /** MQTT 5.0 reason code "Protocol Error". */
    private static final byte PROTOCOL_ERROR = (byte) 0x82;
    /** MQTT 5.0 reason code "Session taken over" sent to the connection a new CONNECT displaces. */
    private static final byte SESSION_TAKEN_OVER = (byte) 0x8E;
    /** MQTT 5.0 SUBACK reason code "Topic Filter invalid". */
    private static final int SUBACK_TOPIC_FILTER_INVALID = 0x8F;
    /** MQTT 5.0 SUBACK reason code for a subscription option that cannot be combined ("Shared Subscriptions not supported"). */
    private static final int SUBACK_SHARED_NOT_SUPPORTED = 0x9E;

    private static final String DASHBOARD_TOPIC_PREFIX = "$SYS/dashboard/";
    /** Client id prefix reserved for the admin console's live-data connection ("admin-<random>"). */
    private static final String DASHBOARD_CLIENT_ID_PREFIX = "admin-";
    private static final String SUBSCRIPTION_NAMESPACE = "route.subscription";
    private static final String SESSION_NAMESPACE = "session.client";
    private static final String OP_REGISTER = "register";
    private static final String OP_UNREGISTER = "unregister";
    private static final String OP_ONLINE = "online";
    private static final String OP_AUTH_CACHE_EVICT = "auth_cache_evict";
    private static final long SESSION_EXPIRY_IMMEDIATE = 0L;
    /**
     * Session expiry applied to MQTT 3.1.1 persistent sessions, which have no way to state one. The former
     * default (never) made offline sessions and their queues grow without bound; 0 restores it. MQTT 5
     * clients keep the interval they asked for.
     */
    private volatile long persistentSessionExpirySeconds = 604800L;
    private static final long RETAINED_RETRY_INTERVAL_MS = 2000L;
    private static final long ADMIN_SUBSCRIPTIONS_SYNC_DEBOUNCE_MS = 300L;

    private final SessionRegistry sessionRegistry;
    private final SubscriptionRegistry subscriptionRegistry;
    private final RetainedMessageStore retainedMessageStore;
    private final WillMessageStore willMessageStore;
    private final boolean willPersistenceEnabled;
    private final BrokerTimerWheel timerWheel;
    private final SessionStateManager sessionStateManager;
    private final BrokerInflightManager inflightManager;
    private final ClientAuthenticator clientAuthenticator;
    private final ClientBlacklist clientBlacklist;
    private final AclAuthorizer aclAuthorizer;
    private final SharedSubscriptionManager sharedSubscriptionManager;
    private final MessageBridge messageBridge;
    private volatile boolean bridgeEnabled;
    private final boolean retainedEnabled;
    private final GlobalSubscriptionRegistry globalSubscriptionRegistry;
    private final String nodeId;
    private final AsyncMetadataCommandSubmitter metadataCommandSubmitter;
    private final PublishRouter publishRouter;
    private final BrokerEventPublisher eventPublisher;
    private final AdminReporter adminReporter;
    private volatile List<String> bridgeTopicFilters;
    private final int maxAllowedQos;
    private final int maxSubscriptionsPerClient;
    private final int maxWillPayloadBytes;
    private final RetainedCommandReplicator retainedCommandReplicator;
    private final BrokerRateLimiter rateLimiter;
    private final ScheduledExecutorService maintenanceExecutor;
    private final VirtualThreadBulkheadExecutor connectAuthExecutor;
    private final VirtualThreadBulkheadExecutor publishAclExecutor;
    private volatile RuleEngine ruleEngine;
    private volatile LogTraceManager logTraceManager;
    private volatile PersistentSessionStore persistentSessionStore = PersistentSessionStore.NOOP;
    private final AtomicBoolean draining = new AtomicBoolean(false);
    // Flipped by shutdown(); afterwards protocol callbacks are ignored instead of reaching
    // executors, stores or the RocksDB engine that the shutdown sequence is releasing.
    private final AtomicBoolean closed = new AtomicBoolean(false);
    // Striped per-client locks that serialize a session's teardown (onDisconnect, session expiry)
    // against the set-up of its successor. A client id can be taken over by a new connection while
    // the previous connection's cleanup is still running on another event loop; without the lock that
    // cleanup could remove the new session from the registry and tear down its freshly built state.
    private static final int SESSION_LOCK_STRIPES = 64;
    private final Object[] sessionLifecycleLocks = newSessionLifecycleLocks();
    private final SecurityPipelineMetrics securityPipelineMetrics;
    private final ConcurrentMap<String, Long> adminSubscriptionsSyncDeadlineByClient = new ConcurrentHashMap<>();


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
            BrokerRateLimitConfig rateLimitConfig) {
        this.sessionRegistry = sessionRegistry;
        this.subscriptionRegistry = subscriptionRegistry;
        this.retainedMessageStore = retainedMessageStore;
        this.clientAuthenticator = clientAuthenticator;
        this.clientBlacklist = clientBlacklist == null ? ClientBlacklist.NOOP : clientBlacklist;
        this.aclAuthorizer = aclAuthorizer;
        this.sharedSubscriptionManager = sharedSubscriptionManager == null
            ? new SharedSubscriptionManager()
            : sharedSubscriptionManager;
        this.messageBridge = messageBridge == null ? MessageBridge.NOOP : messageBridge;
        this.bridgeEnabled = bridgeEnabled;
        this.retainedEnabled = retainedEnabled;
        this.willMessageStore = willMessageStore == null ? WillMessageStore.NOOP : willMessageStore;
        this.willPersistenceEnabled = this.willMessageStore != WillMessageStore.NOOP;
        this.timerWheel = new BrokerTimerWheel();
        this.sessionStateManager = new SessionStateManager(this.timerWheel);
        this.inflightManager = new BrokerInflightManager(qos1InflightStore, qos2InflightStore, LOG, this.timerWheel);
        this.inflightManager.bindSessionRegistry(this.sessionRegistry);
        this.globalSubscriptionRegistry = globalSubscriptionRegistry;
        this.nodeId = (nodeId == null || nodeId.isBlank()) ? "node-1" : nodeId;
        MetadataCommandGateway nonNullGateway = Objects.requireNonNull(metadataCommandGateway, "metadataCommandGateway");
        this.metadataCommandSubmitter = new AsyncMetadataCommandSubmitter(nonNullGateway, LOG);
        ClusterMessageDispatcher nonNullDispatcher = Objects.requireNonNull(clusterMessageDispatcher, "clusterMessageDispatcher");
        this.adminReporter = adminReporter == null ? AdminReporter.NOOP : adminReporter;
        String resolvedClusterId = (dashboardClusterId == null || dashboardClusterId.isBlank())
            ? "default"
            : dashboardClusterId.trim();
        this.bridgeTopicFilters = parseBridgeTopicFilters(bridgeTopicFilters);
        this.maxAllowedQos = normalizeMaxQos(maxAllowedQos);
        this.publishRouter = new PublishRouter(
            this.sessionRegistry,
            this.subscriptionRegistry,
            this.globalSubscriptionRegistry,
            this.sharedSubscriptionManager,
            this.inflightManager,
            nonNullDispatcher,
            this.nodeId,
            this.maxAllowedQos,
            publishNoLocalEnabled,
            this.sessionStateManager,
            LOG
        );
        this.inflightManager.setInflightSlotFreedListener(this::drainQueuedMessagesLater);
        this.eventPublisher = new BrokerEventPublisher(
            this.publishRouter,
            resolvedClusterId,
            this.nodeId,
            this::shouldBridgeTopic
        );
        this.maxSubscriptionsPerClient = Math.max(1, maxSubscriptionsPerClient);
        this.maxWillPayloadBytes = maxWillPayloadBytes <= 0 ? 1024 * 1024 : maxWillPayloadBytes;
        this.rateLimiter = new BrokerRateLimiter(rateLimitConfig);
        this.retainedCommandReplicator = new RetainedCommandReplicator(this.metadataCommandSubmitter, this.nodeId, LOG);
        this.maintenanceExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "jmqx-maintenance");
            thread.setDaemon(true);
            return thread;
        });
        this.connectAuthExecutor = new VirtualThreadBulkheadExecutor("jmqx-connect-auth", 256, 2048, 100L);
        this.publishAclExecutor = new VirtualThreadBulkheadExecutor("jmqx-publish-acl", 512, 4096, 100L);
        this.securityPipelineMetrics = new SecurityPipelineMetrics(LOG);
        this.maintenanceExecutor.scheduleAtFixedRate(
            this::runPeriodicMaintenance,
            RETAINED_RETRY_INTERVAL_MS,
            RETAINED_RETRY_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        );
    }

    public void updateBridgeSettings(boolean enabled, String rawTopicFilters) {
        this.bridgeEnabled = enabled;
        this.bridgeTopicFilters = parseBridgeTopicFilters(rawTopicFilters);
    }

    public void setRuleEngine(RuleEngine ruleEngine) {
        this.ruleEngine = ruleEngine;
    }

    public void setLogTraceManager(LogTraceManager logTraceManager) {
        this.logTraceManager = logTraceManager;
        this.publishRouter.setLogTraceManager(logTraceManager);
    }

    private boolean isTracingEnabled() {
        LogTraceManager tracer = this.logTraceManager;
        return tracer != null && tracer.hasActiveTraces();
    }

    private void traceEvent(
        String level,
        String event,
        String clientId,
        String clientIp,
        String username,
        String topic,
        int qos,
        boolean retain,
        byte[] payload,
        String detail
    ) {
        LogTraceManager tracer = this.logTraceManager;
        if (tracer != null) {
            tracer.emit(level, event, clientId, clientIp, username, topic, qos, retain, payload, detail);
        }
    }

    public void setOfflineMQueueStore(OfflineMQueueStore offlineMQueueStore) {
        this.sessionStateManager.setOfflineMQueueStore(offlineMQueueStore);
    }

    public void setPersistentSessionStore(PersistentSessionStore persistentSessionStore) {
        this.persistentSessionStore = persistentSessionStore == null
            ? PersistentSessionStore.NOOP
            : persistentSessionStore;
    }

    private void persistSessionSnapshot(String clientId, long sessionExpirySeconds, long expireAtMs) {
        PersistentSessionStore store = this.persistentSessionStore;
        if (store == PersistentSessionStore.NOOP || clientId == null || clientId.isBlank()) {
            return;
        }
        Map<String, Integer> rawSubs = subscriptionRegistry.findSubscriptions(clientId);
        Map<String, SubscriptionOptions> fullSubs = new HashMap<>(Math.max(16, rawSubs.size() * 2));
        for (Map.Entry<String, Integer> entry : rawSubs.entrySet()) {
            String filter = entry.getKey();
            SubscriptionOptions opts = subscriptionRegistry.findSubscriptionOptions(clientId, filter);
            fullSubs.put(filter, opts == null ? SubscriptionOptions.qosOnly(entry.getValue()) : opts);
        }
        store.save(new PersistentSessionStore.PersistedSession(clientId, sessionExpirySeconds, expireAtMs, fullSubs));
    }

    private void restorePersistedSubscriptions(String clientId, PersistentSessionStore.PersistedSession persisted) {
        if (persisted == null || persisted.subscriptions().isEmpty()) {
            return;
        }
        persisted.subscriptions().forEach((topicFilter, options) -> {
            SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
            if (shared != null && !sharedSubscriptionManager.register(shared.group(), clientId)) {
                return;
            }
            boolean firstLocal = subscriptionRegistry.subscribeAndCheckFirst(clientId, topicFilter, options);
            if (firstLocal) {
                applyGlobalRegisterAfterLocal(topicFilter);
            }
        });
    }

    public void setDraining(boolean draining) {
        this.draining.set(draining);
    }

    public boolean isDraining() {
        return draining.get();
    }

    public void publishRuleRepublish(String topic, byte[] payload, int qos, boolean retain) {
        if (closed.get() || topic == null || topic.isBlank() || payload == null) {
            return;
        }
        RoutablePayload routablePayload = RoutablePayload.fromBytes(payload);
        try {
            processApplicationPublish("$rule", topic, routablePayload, qos, retain, 0L, MqttProperties.NO_PROPERTIES, false);
        } finally {
            routablePayload.release();
        }
    }

    public SecurityPipelineMetrics.Snapshot securityPipelineMetricsSnapshot() {
        return securityPipelineMetrics.snapshot();
    }

    @Override
    public void onMessage(ChannelHandlerContext ctx, MqttMessage message) {
        if (closed.get()) {
            // Shutdown released (or is releasing) the handlers' dependencies; drop the packet and
            // let the client reconnect elsewhere instead of touching them.
            ctx.close();
            return;
        }
        // Close immediately on decode failure to avoid keeping an invalid connection alive.
        if (message.decoderResult().isFailure()) {
            LOG.warning(() -> "[PROTO] decode failed, remote=" + ctx.channel().remoteAddress());
            ctx.close();
            return;
        }

        // Dispatch by MQTT message type.
        MqttMessageType messageType = message.fixedHeader().messageType();
        if (shouldRejectWhileConnectPending(ctx.channel(), messageType)) {
            LOG.warning(() -> "[CONNECT] closing connection because protocol message arrived before CONNACK, remote="
                + ctx.channel().remoteAddress() + ", messageType=" + messageType);
            ctx.close();
            return;
        }
        switch (messageType) {
            case CONNECT -> handleConnect(ctx, (MqttConnectMessage) message);
            case SUBSCRIBE -> handleSubscribe(ctx, (MqttSubscribeMessage) message);
            case UNSUBSCRIBE -> handleUnsubscribe(ctx, (MqttUnsubscribeMessage) message);
            case PUBLISH -> handlePublish(ctx, (MqttPublishMessage) message);
            case PUBACK -> handlePubAck(ctx, message);
            case PUBREC -> handlePubRec(ctx, message);
            case PUBREL -> handlePubRel(ctx, message);
            case PUBCOMP -> handlePubComp(ctx, message);
            case PINGREQ -> {
                LOG.fine(() -> "[PING] clientId=" + currentClientId(ctx.channel()));
                ctx.writeAndFlush(new MqttMessage(
                        new MqttFixedHeader(MqttMessageType.PINGRESP, false, MqttQoS.AT_MOST_ONCE, false, 0)
                ));
            }
            case DISCONNECT -> handleDisconnectPacket(ctx, message);
            default -> {
            }
        }
    }

    @Override
    public void onWritabilityChanged(Channel channel) {
        if (!channel.isWritable() || closed.get()) {
            return;
        }
        String clientId = channel.attr(CLIENT_ID).get();
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        // Messages held back while the socket buffer was full are sent once it drained.
        drainQueuedMessagesLater(clientId);
    }

    private void drainQueuedMessagesLater(String clientId) {
        if (!this.sessionStateManager.hasQueuedMessages(clientId)) {
            return;
        }
        this.sessionRegistry.get(clientId).ifPresent(session -> {
            Channel ch = session.channel();
            if (ch != null && ch.isActive()) {
                ch.eventLoop().execute(() -> this.publishRouter.drainQueuedMessages(clientId, ch));
            }
        });
    }

    @Override
    public void onDisconnect(Channel channel) {
        String clientId = channel.attr(CLIENT_ID).get();
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        // Run the cleanup exactly once per channel: a stale session check below cannot tell a
        // second invocation for the same (already removed) session from a brand new one, which
        // used to publish the will message twice when exceptionCaught and channelInactive
        // both reported the connection.
        AtomicBoolean candidate = new AtomicBoolean(false);
        AtomicBoolean existing = channel.attr(DISCONNECT_HANDLED).setIfAbsent(candidate);
        AtomicBoolean handled = existing == null ? candidate : existing;
        if (!handled.compareAndSet(false, true)) {
            return;
        }
        if (closed.get()) {
            return;
        }

        synchronized (sessionLifecycleLock(clientId)) {
            disconnectSession(channel, clientId);
        }
    }

    private void disconnectSession(Channel channel, String clientId) {
        ClientSession session = sessionRegistry.get(clientId).orElse(null);
        if (session != null) {
            // Another connection has taken the client id over: its session owns the state now.
            if (session.channel() != channel || !sessionRegistry.remove(clientId, channel)) {
                LOG.fine(() -> "[SESSION] ignoring stale channel disconnect clientId=" + clientId);
                return;
            }
        }
        String username = session == null ? null : session.username();
        String connectionType = session == null ? null : session.connectionType();
        String serviceNodeIp = session == null ? null : session.serviceNodeIp();
        int keepAliveSeconds = session == null ? 0 : session.keepAliveSeconds();
        String clientIp = resolveClientIp(channel);
        boolean cleanStart = Optional.ofNullable(channel.attr(CLEAN_START).get()).orElse(false);
        long sessionExpirySeconds = session == null ? SESSION_EXPIRY_IMMEDIATE : session.sessionExpiryIntervalSeconds();
        boolean gracefulDisconnect = Optional.ofNullable(channel.attr(GRACEFUL_DISCONNECT).get()).orElse(false);
        WillMessage willToPublish = gracefulDisconnect ? null : resolveWillMessage(channel, clientId);
        // The will is consumed by this disconnect whatever happens below; the attribute must not hand it
        // out a second time (e.g. to a late channelInactive after a takeover).
        channel.attr(WILL_MESSAGE).set(null);
        long willDelaySeconds = willToPublish == null ? 0L : willToPublish.willDelayIntervalSeconds();

        clientAuthenticator.evictCache(clientId, username);
        applyGlobalClientAuthCacheEvictAfterDisconnect(clientId, username);
        adminReporter.removeClientSession(clientId);
        inflightManager.removeRuntimeState(clientId);

        boolean hasWill = willToPublish != null;
        Runnable onWillFire = () -> {
            if (willToPublish != null) {
                long expireAtMs = willToPublish.messageExpiryIntervalSeconds() > 0L
                    ? System.currentTimeMillis() + willToPublish.messageExpiryIntervalSeconds() * 1000L
                    : 0L;
                publishInternal(
                    clientId,
                    willToPublish.topic(),
                    willToPublish.payload(),
                    willToPublish.qos(),
                    willToPublish.retain(),
                    expireAtMs,
                    MqttProperties.NO_PROPERTIES
                );
                if (isTracingEnabled()) {
                    traceEvent("WARN", "mqtt_will_published", clientId, clientIp, username,
                        willToPublish.topic(), willToPublish.qos(), willToPublish.retain(),
                        willToPublish.payload(), "delaySeconds=" + willDelaySeconds);
                }
                LOG.fine(() -> "[WILL] published clientId=" + clientId + ", topic=" + willToPublish.topic());
            }
            willMessageStore.remove(clientId);
        };
        Runnable onSessionExpire = () -> {
            synchronized (sessionLifecycleLock(clientId)) {
                // The client reconnected before the session expired: the new session owns the state.
                if (sessionRegistry.get(clientId).isPresent()) {
                    return;
                }
                expireSessionState(clientId, cleanStart, sessionExpirySeconds);
            }
        };

        boolean retainedOffline = sessionStateManager.onDisconnect(
            clientId,
            hasWill,
            willDelaySeconds,
            onWillFire,
            onSessionExpire
        );
        if (retainedOffline) {
            long expireAtMs = sessionExpirySeconds >= SessionState.INFINITE_SESSION_EXPIRY_SECONDS
                ? 0L
                : System.currentTimeMillis() + Math.min(Math.max(0L, sessionExpirySeconds), Long.MAX_VALUE / 1000L) * 1000L;
            persistSessionSnapshot(clientId, sessionExpirySeconds, expireAtMs);
        } else {
            persistentSessionStore.delete(clientId);
        }
        if (!hasWill) {
            willMessageStore.remove(clientId);
        }
        eventPublisher.publishClientDisconnected(
            clientId,
            clientIp,
            username,
            connectionType,
            serviceNodeIp,
            keepAliveSeconds,
            gracefulDisconnect,
            (topic, payload, qos) -> publishInternal("system", topic, payload, qos, false)
        );
        if (isTracingEnabled()) {
            traceEvent("INFO", "mqtt_disconnected", clientId, clientIp, username, "", 0, false, null,
                "graceful=" + gracefulDisconnect + " cleanStart=" + cleanStart + " hasWill=" + hasWill);
        }
        LOG.fine(() -> "[SESSION] offline clientId=" + clientId
            + ", cleanStart=" + cleanStart + ", sessionExpirySeconds=" + sessionExpirySeconds
            + ", retainedOffline=" + retainedOffline);
    }

    /** MQTT 5 learns the reason (0x82) before the connection is closed; MQTT 3.1.1 is just closed. */
    private void rejectProtocolError(ChannelHandlerContext ctx, String clientId) {
        if (clientId != null && isMqtt5Session(clientId)) {
            ctx.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(PROTOCOL_ERROR))
                .addListener(future -> ctx.close());
            return;
        }
        ctx.close();
    }

    private boolean isMqtt5Session(String clientId) {
        return sessionRegistry.get(clientId).map(session -> session.protocolVersion() == MqttVersion.MQTT_5).orElse(false);
    }

    /**
     * MQTT-3.1.4-2/3: a client id already in use is taken over. The displaced connection is told why (MQTT 5),
     * then its session is torn down exactly like a disconnect that was not graceful: will message (subject
     * to its delay and to the new connection arriving), disconnect event, cache eviction. Its own
     * channelInactive runs later and finds nothing left to do.
     */
    private void supersedePreviousSession(String clientId) {
        ClientSession previous = sessionRegistry.get(clientId).orElse(null);
        if (previous == null) {
            return;
        }
        Channel previousChannel = previous.channel();
        boolean connected = previousChannel != null && previousChannel.isActive();
        if (connected && previous.protocolVersion() == MqttVersion.MQTT_5) {
            previousChannel.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(SESSION_TAKEN_OVER));
        }
        // The teardown runs here, before the client id is reused. The displaced channel's own
        // channelInactive (fired by the close below) must not run it a second time.
        if (previousChannel != null) {
            previousChannel.attr(DISCONNECT_HANDLED).setIfAbsent(new AtomicBoolean(true));
        }
        disconnectSession(previousChannel, clientId);
        if (connected) {
            previousChannel.close();
        }
    }

    public PublishRouter publishRouter() {
        return publishRouter;
    }

    public BrokerInflightManager inflightManager() {
        return inflightManager;
    }

    public void setPersistentSessionExpirySeconds(long seconds) {
        this.persistentSessionExpirySeconds = Math.max(0L, seconds);
    }

    /** 0 means "never expire". */
    private static long persistentSessionExpiry(long configuredSeconds) {
        return configuredSeconds <= 0L ? Long.MAX_VALUE : configuredSeconds;
    }

    private void expireSessionState(String clientId, boolean cleanStart, long sessionExpirySeconds) {
        if (shouldClearSessionState(cleanStart, sessionExpirySeconds) || sessionStateManager.get(clientId) == null) {
            inflightManager.clearPersistentState(clientId);
            sharedSubscriptionManager.removeClient(clientId);
            Set<String> removedLastTopics = subscriptionRegistry.removeClientAndCollectLastTopics(clientId);
            removedLastTopics.forEach(this::applyGlobalUnregisterAfterLocal);
        }
        persistentSessionStore.delete(clientId);
        willMessageStore.remove(clientId);
    }

    private Object sessionLifecycleLock(String clientId) {
        return sessionLifecycleLocks[Math.floorMod(clientId.hashCode(), sessionLifecycleLocks.length)];
    }

    private static Object[] newSessionLifecycleLocks() {
        Object[] locks = new Object[SESSION_LOCK_STRIPES];
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }
        return locks;
    }

    private void handleConnect(ChannelHandlerContext ctx, MqttConnectMessage message) {
        if (rejectDuplicateConnectWhilePending(ctx)) {
            return;
        }
        if (ctx.channel().attr(CLIENT_ID).get() != null) {
            // MQTT-3.1.0-2: a second CONNECT on an established connection is a protocol violation. Running
            // the connect flow again would make the channel take over its own session and close itself.
            LOG.warning(() -> "[CONNECT] second CONNECT on an established connection, closing remote="
                + ctx.channel().remoteAddress());
            if (resolveMqttVersion(message) == MqttVersion.MQTT_5) {
                ctx.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(PROTOCOL_ERROR));
            }
            ctx.close();
            return;
        }
        MqttVersion mqttVersion = validateConnectVersion(ctx, message);
        if (mqttVersion == null) {
            return;
        }
        boolean mqtt5 = mqttVersion == MqttVersion.MQTT_5;
        if (draining.get()) {
            LOG.fine(() -> "[CONNECT] rejected because node is draining, remote=" + ctx.channel().remoteAddress());
            rejectConnection(
                ctx,
                mqtt5
                    ? MqttConnectReturnCode.CONNECTION_REFUSED_SERVER_UNAVAILABLE_5
                    : MqttConnectReturnCode.CONNECTION_REFUSED_SERVER_UNAVAILABLE,
                mqtt5
            );
            return;
        }
        if (isConnectRateLimited(ctx, mqtt5)) {
            return;
        }
        boolean cleanStart = message.variableHeader().isCleanSession();
        String clientId = message.payload().clientIdentifier();
        boolean serverAssignedClientId = false;
        if (clientId == null || clientId.isBlank()) {
            if (mqtt5 && cleanStart) {
                clientId = "jmqx-" + UUID.randomUUID();
                serverAssignedClientId = true;
            } else {
                LOG.warning(() -> "[CONNECT] rejected empty clientId, remote=" + ctx.channel().remoteAddress());
                rejectConnection(
                    ctx,
                    mqtt5
                        ? MqttConnectReturnCode.CONNECTION_REFUSED_CLIENT_IDENTIFIER_NOT_VALID
                        : MqttConnectReturnCode.CONNECTION_REFUSED_IDENTIFIER_REJECTED,
                    mqtt5
                );
                return;
            }
        }
        PendingConnectContext connectContext = buildPendingConnectContext(
            ctx, message, mqttVersion, mqtt5, clientId, serverAssignedClientId
        );
        if (connectContext == null) {
            return;
        }
        if (rejectBlacklistedConnect(ctx, connectContext.clientId(), connectContext.clientIp(), mqtt5)) {
            return;
        }
        startConnectAuthentication(ctx, connectContext);
    }

    private boolean rejectDuplicateConnectWhilePending(ChannelHandlerContext ctx) {
        if (!ctx.channel().hasAttr(CONNECT_IN_PROGRESS)
            || !Boolean.TRUE.equals(ctx.channel().attr(CONNECT_IN_PROGRESS).get())) {
            return false;
        }
        LOG.warning(() -> "[CONNECT] duplicate CONNECT while authentication in progress, remote=" + ctx.channel().remoteAddress());
        ctx.close();
        return true;
    }

    private MqttVersion validateConnectVersion(ChannelHandlerContext ctx, MqttConnectMessage message) {
        MqttVersion mqttVersion = resolveMqttVersion(message);
        if (mqttVersion == null) {
            LOG.warning(() -> "[CONNECT] rejected unknown protocol version, remote=" + ctx.channel().remoteAddress()
                + ", version=" + message.variableHeader().version());
            rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_UNACCEPTABLE_PROTOCOL_VERSION, false);
            return null;
        }
        if (mqttVersion == MqttVersion.MQTT_5
            || mqttVersion == MqttVersion.MQTT_3_1
            || mqttVersion == MqttVersion.MQTT_3_1_1) {
            return mqttVersion;
        }
        LOG.warning(() -> "[CONNECT] rejected unsupported protocol version, remote=" + ctx.channel().remoteAddress()
            + ", version=" + message.variableHeader().version());
        rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_UNACCEPTABLE_PROTOCOL_VERSION, false);
        return null;
    }

    private String validateConnectClientId(ChannelHandlerContext ctx, MqttConnectMessage message, boolean mqtt5) {
        String clientId = message.payload().clientIdentifier();
        if (clientId != null && !clientId.isBlank()) {
            return clientId;
        }
        LOG.warning(() -> "[CONNECT] rejected empty clientId, remote=" + ctx.channel().remoteAddress());
        rejectConnection(
            ctx,
            mqtt5
                ? MqttConnectReturnCode.CONNECTION_REFUSED_CLIENT_IDENTIFIER_NOT_VALID
                : MqttConnectReturnCode.CONNECTION_REFUSED_IDENTIFIER_REJECTED,
            mqtt5
        );
        return null;
    }

    private PendingConnectContext buildPendingConnectContext(
        ChannelHandlerContext ctx,
        MqttConnectMessage message,
        MqttVersion mqttVersion,
        boolean mqtt5,
        String clientId,
        boolean serverAssignedClientId
    ) {
        if (rejectOversizeWillPayload(ctx, message, clientId, mqtt5)) {
            return null;
        }
        boolean cleanStart = message.variableHeader().isCleanSession();
        MqttProperties connectProps = mqtt5 ? message.variableHeader().properties() : MqttProperties.NO_PROPERTIES;
        int receiveMaximum = mqtt5
            ? readIntProperty(connectProps, MqttProperties.MqttPropertyType.RECEIVE_MAXIMUM, SessionState.DEFAULT_RECEIVE_MAXIMUM)
            : SessionState.DEFAULT_RECEIVE_MAXIMUM;
        int maxPacketSize = mqtt5
            ? readIntProperty(connectProps, MqttProperties.MqttPropertyType.MAXIMUM_PACKET_SIZE, 0)
            : 0;
        return new PendingConnectContext(
            mqttVersion,
            mqtt5,
            clientId,
            serverAssignedClientId,
            resolveConnectUsername(ctx, message, clientId),
            resolveConnectPassword(message),
            resolveClientIp(ctx.channel()),
            resolveConnectionType(ctx.channel()),
            cleanStart,
            mqtt5
                ? resolveSessionExpiryIntervalSeconds(message)
                : (cleanStart
                    ? SESSION_EXPIRY_IMMEDIATE
                    : persistentSessionExpiry(persistentSessionExpirySeconds)),
            Math.max(message.variableHeader().keepAliveTimeSeconds(), 0),
            receiveMaximum,
            maxPacketSize,
            resolveServiceNodeIp(ctx.channel()),
            buildWillMessage(message, mqtt5),
            System.nanoTime()
        );
    }

    private String resolveConnectUsername(ChannelHandlerContext ctx, MqttConnectMessage message, String clientId) {
        String username = normalize(message.payload().userName());
        if (username == null) {
            username = normalize(ctx.channel().attr(WS_USERNAME).get());
        }
        return username == null ? clientId : username;
    }

    private String resolveConnectPassword(MqttConnectMessage message) {
        byte[] passwordBytes = message.payload().passwordInBytes();
        if (passwordBytes == null) {
            return null;
        }
        return new String(passwordBytes, StandardCharsets.UTF_8);
    }

    private String resolveConnectionType(Channel channel) {
        String connectionType = normalize(channel.attr(CONNECTION_TYPE).get());
        return connectionType == null ? "mqtt" : connectionType;
    }

    private boolean rejectOversizeWillPayload(
        ChannelHandlerContext ctx,
        MqttConnectMessage message,
        String clientId,
        boolean mqtt5
    ) {
        if (!isWillPayloadTooLarge(message)) {
            return false;
        }
        LOG.warning(() -> "[CONNECT] rejected oversize will payload, clientId=" + clientId
            + ", maxWillPayloadBytes=" + maxWillPayloadBytes);
        if (isTracingEnabled()) {
            traceEvent("WARN", "mqtt_connect_failed", clientId, resolveClientIp(ctx.channel()),
                message.payload().userName(), "", 0, false, null,
                "reason=will_payload_too_large max=" + maxWillPayloadBytes);
        }
        rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED, mqtt5);
        return true;
    }

    private boolean rejectBlacklistedConnect(ChannelHandlerContext ctx, String clientId, String clientIp, boolean mqtt5) {
        if (!clientBlacklist.isBlocked(clientId, clientIp)) {
            return false;
        }
        LOG.warning(() -> "[CONNECT] blacklisted client rejected, clientId=" + clientId + ", clientIp=" + clientIp);
        if (isTracingEnabled()) {
            traceEvent("WARN", "mqtt_connect_failed", clientId, clientIp, "", "", 0, false, null,
                "reason=blacklisted");
        }
        rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED, mqtt5);
        return true;
    }

    private void startConnectAuthentication(ChannelHandlerContext ctx, PendingConnectContext connectContext) {
        AuthResult fastResult;
        try {
            fastResult = clientAuthenticator.tryAuthenticateFast(
                connectContext.clientId(),
                connectContext.username(),
                connectContext.password()
            );
        } catch (Throwable throwable) {
            completeConnectAfterAuth(ctx, connectContext, null, throwable);
            return;
        }
        if (fastResult != null) {
            completeConnectAfterAuth(ctx, connectContext, fastResult, null);
            return;
        }
        ctx.channel().attr(CONNECT_IN_PROGRESS).set(true);
        authenticateConnectAsync(connectContext).whenComplete((authResult, error) ->
            executeOnEventLoop(ctx, () -> completeConnectAfterAuth(ctx, connectContext, authResult, error))
        );
    }

    /**
     * handle subscribe message
     *
     * @param ctx     ctx
     * @param message message
     */
    private void handleSubscribe(ChannelHandlerContext ctx, MqttSubscribeMessage message) {
        String clientId = currentClientId(ctx.channel());
        if (clientId == null) {
            ctx.close();
            return;
        }

        List<MqttTopicSubscription> topicSubscriptions = message.payload().topicSubscriptions();
        int messageId = message.variableHeader().messageId();
        int subscriptionId = extractSubscriptionIdentifier(message);
        if (topicSubscriptions == null || topicSubscriptions.isEmpty()) {
            applySubscribeAfterAcl(ctx, clientId, messageId, subscriptionId, Collections.emptyList(), new AclDecision[0]);
            return;
        }

        Optional<ClientSession> sessionOptional = sessionRegistry.get(clientId);
        boolean superuser = sessionOptional.map(ClientSession::superuser).orElse(false);
        String username = sessionOptional.map(ClientSession::username).orElse(null);
        Map<String, Integer> existingSubscriptions = subscriptionRegistry.findSubscriptions(clientId);
        boolean atSubscriptionLimit = existingSubscriptions.size() >= maxSubscriptionsPerClient;

        int size = topicSubscriptions.size();
        AclDecision[] decisions = new AclDecision[size];
        List<CompletableFuture<Void>> asyncChecks = null;
        for (int i = 0; i < size; i++) {
            String topicFilter = topicSubscriptions.get(i).topicFilter();
            if (atSubscriptionLimit && !existingSubscriptions.containsKey(topicFilter)) {
                decisions[i] = AclDecision.DENY;
                continue;
            }
            if (superuser) {
                decisions[i] = isDashboardSession(clientId, true) && !isDashboardFeedTopic(topicFilter)
                    ? AclDecision.DENY
                    : AclDecision.ALLOW;
                continue;
            }
            String normalizedFilter = SharedSubscription.normalizeTopicFilter(topicFilter);
            AclRequest aclRequest = new AclRequest(clientId, username, normalizedFilter, AclAction.SUBSCRIBE);
            AclDecision fastDecision;
            try {
                fastDecision = aclAuthorizer.tryAuthorizeFast(aclRequest);
            } catch (Throwable throwable) {
                LOG.log(Level.WARNING, "[ACL] fast subscribe acl failed clientId=" + clientId
                    + ", topicFilter=" + topicFilter, throwable);
                fastDecision = AclDecision.DENY;
            }
            if (fastDecision != null) {
                decisions[i] = fastDecision;
                continue;
            }
            if (asyncChecks == null) {
                asyncChecks = new ArrayList<>(size - i);
            }
            final int index = i;
            asyncChecks.add(
                authorizeAclAsync(aclRequest).handle((decision, error) -> {
                    if (error != null) {
                        LOG.log(Level.WARNING, "[ACL] async subscribe acl failed clientId=" + clientId
                            + ", topicFilter=" + topicFilter, error);
                        decisions[index] = AclDecision.DENY;
                    } else {
                        decisions[index] = decision == AclDecision.ALLOW ? AclDecision.ALLOW : AclDecision.DENY;
                    }
                    return null;
                })
            );
        }

        if (asyncChecks == null) {
            applySubscribeAfterAcl(ctx, clientId, messageId, subscriptionId, topicSubscriptions, decisions);
            return;
        }

        CompletableFuture.allOf(asyncChecks.toArray(new CompletableFuture[0]))
            .whenComplete((ignored, error) -> executeOnEventLoop(ctx, () -> {
                if (!ctx.channel().isActive()) {
                    return;
                }
                applySubscribeAfterAcl(ctx, clientId, messageId, subscriptionId, topicSubscriptions, decisions);
            }));
    }

    private void applySubscribeAfterAcl(
        ChannelHandlerContext ctx,
        String clientId,
        int messageId,
        int subscriptionId,
        List<MqttTopicSubscription> topicSubscriptions,
        AclDecision[] decisions
    ) {
        Map<String, Integer> existingSubscriptions = subscriptionRegistry.findSubscriptions(clientId);
        int projectedSubscriptionCount = existingSubscriptions.size();
        Set<String> packetNewSubscriptions = new LinkedHashSet<>();
        List<Integer> grantedQos = new ArrayList<>(topicSubscriptions.size());
        Set<String> retainedReplayFilters = retainedEnabled ? new LinkedHashSet<>() : Collections.emptySet();
        String traceClientIp = isTracingEnabled() ? resolveClientIp(ctx.channel()) : "";
        String traceUsername = isTracingEnabled()
            ? sessionRegistry.get(clientId).map(ClientSession::username).orElse("")
            : "";
        for (int i = 0; i < topicSubscriptions.size(); i++) {
            MqttTopicSubscription subscription = topicSubscriptions.get(i);
            String topicFilter = subscription.topicFilter();
            String normalizedFilter = SharedSubscription.normalizeTopicFilter(topicFilter);
            // MQTT-4.7.3 / MQTT-4.8.2: a malformed filter is refused, not stored as a literal topic name.
            TopicFilterValidator.Result validity = TopicFilterValidator.validateSubscriptionFilter(topicFilter);
            if (validity != TopicFilterValidator.Result.OK) {
                grantedQos.add(SUBACK_TOPIC_FILTER_INVALID);
                if (isTracingEnabled()) {
                    traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=invalid_topic_filter_" + validity.name());
                }
                LOG.warning(() -> "[SUBSCRIBE] refused invalid topic filter clientId=" + clientId
                    + ", topicFilter=" + topicFilter + ", reason=" + validity);
                continue;
            }
            // MQTT-3.8.3-4: No Local is not defined for shared subscriptions.
            boolean isShared = SharedSubscription.parse(topicFilter) != null;
            if (isShared && subscription.option() != null && subscription.option().isNoLocal()) {
                grantedQos.add(SUBACK_SHARED_NOT_SUPPORTED);
                LOG.warning(() -> "[SUBSCRIBE] refused No Local on a shared subscription clientId=" + clientId
                    + ", topicFilter=" + topicFilter);
                continue;
            }
            boolean isExisting = existingSubscriptions.containsKey(topicFilter) || packetNewSubscriptions.contains(topicFilter);
            if (!isExisting && projectedSubscriptionCount >= maxSubscriptionsPerClient) {
                grantedQos.add(MqttQoS.FAILURE.value());
                if (isTracingEnabled()) {
                    traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=max_subscriptions_exceeded");
                }
                LOG.warning(() -> "[SUBSCRIBE] rejected by maxSubscriptionsPerClient, clientId=" + clientId
                        + ", topicFilter=" + topicFilter + ", limit=" + maxSubscriptionsPerClient);
                continue;
            }
            if (decisions[i] != AclDecision.ALLOW) {
                grantedQos.add(MqttQoS.FAILURE.value());
                if (isTracingEnabled()) {
                    traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=acl_denied");
                }
                LOG.warning(() -> "[ACL] subscribe denied clientId=" + clientId + ", topicFilter=" + topicFilter);
                continue;
            }
            MqttSubscriptionOption rawOption = subscription.option();
            int qos = Math.min(subscription.qualityOfService().value(), 2);
            final int effectiveQos = capByMaxQos(normalizeQos(qos));
            boolean noLocal = rawOption != null && rawOption.isNoLocal();
            boolean retainAsPublished = rawOption != null && rawOption.isRetainAsPublished();
            int retainHandling = rawOption == null ? 0 : rawOption.retainHandling().value();
            SubscriptionOptions options = new SubscriptionOptions(
                effectiveQos,
                noLocal,
                retainAsPublished,
                retainHandling,
                subscriptionId
            );
            SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
            if (shared != null && !sharedSubscriptionManager.register(shared.group(), clientId)) {
                grantedQos.add(MqttQoS.FAILURE.value());
                if (isTracingEnabled()) {
                    traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=shared_group_limit group=" + shared.group());
                }
                LOG.warning(() -> "[SHARED] subscribe rejected by group limit clientId=" + clientId
                    + ", group=" + shared.group() + ", topicFilter=" + topicFilter);
                continue;
            }
            // Update local subscriptions first, then synchronize new global routes asynchronously.
            boolean firstLocal = subscriptionRegistry.subscribeAndCheckFirst(clientId, topicFilter, options);
            if (firstLocal) {
                applyGlobalRegisterAfterLocal(topicFilter);
            }
            if (!isExisting) {
                packetNewSubscriptions.add(topicFilter);
                projectedSubscriptionCount++;
            }
            grantedQos.add(effectiveQos);
            // MQTT 5.0 Retain Handling: 0=always, 1=only if new subscription, 2=never
            boolean shouldReplayRetained = retainedEnabled
                && (retainHandling == 0 || (retainHandling == 1 && !isExisting));
            if (shouldReplayRetained) {
                retainedReplayFilters.add(normalizedFilter);
            }
            if (isTracingEnabled()) {
                traceEvent("INFO", "mqtt_subscribed", clientId, traceClientIp, traceUsername,
                    topicFilter, effectiveQos, false, null,
                    "grantedQos=" + effectiveQos + " noLocal=" + noLocal
                        + (shared != null ? " sharedGroup=" + shared.group() : ""));
            }
            LOG.fine(() -> "[SUBSCRIBE] clientId=" + clientId + ", topicFilter=" + topicFilter
                    + ", qos=" + qos + ", effectiveQos=" + effectiveQos
                    + ", noLocal=" + noLocal + ", retainAsPublished=" + retainAsPublished
                    + ", retainHandling=" + retainHandling + ", subId=" + subscriptionId);
        }

        // Built by hand: Netty's builder only knows QoS values and the generic 0x80 failure.
        ctx.write(new MqttSubAckMessage(
            new MqttFixedHeader(MqttMessageType.SUBACK, false, MqttQoS.AT_MOST_ONCE, false, 0),
            MqttMessageIdVariableHeader.from(messageId),
            new MqttSubAckPayload(grantedQos)
        ));
        if (retainedEnabled && !retainedReplayFilters.isEmpty()) {
            replayRetainedBatch(ctx.channel(), retainedReplayFilters);
        }
        ctx.flush();
        SessionState subState = sessionStateManager.get(clientId);
        if (subState != null && subState.isPersistent()) {
            persistSessionSnapshot(clientId, subState.sessionExpiryIntervalSeconds(), 0L);
        }
        scheduleClientSubscriptionsSync(clientId);
    }

    private void handleUnsubscribe(ChannelHandlerContext ctx, MqttUnsubscribeMessage message) {
        String clientId = currentClientId(ctx.channel());
        if (clientId == null) {
            ctx.close();
            return;
        }

        List<String> topics = message.payload().topics();
        topics.forEach(topicFilter -> {
            SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
            if (shared != null) {
                sharedSubscriptionManager.unregister(shared.group(), clientId);
            }
        });
        Set<String> lastLocalTopics = subscriptionRegistry.unsubscribeBatchAndCollectLast(clientId, topics);
        lastLocalTopics.forEach(this::applyGlobalUnregisterAfterLocal);
        // MQTT-3.10.4: an MQTT 5 UNSUBACK carries one reason code per unsubscribed filter.
        if (isMqtt5Session(clientId)) {
            MqttMessageBuilders.UnsubAckBuilder unsubAck = MqttMessageBuilders.unsubAck()
                .packetId(message.variableHeader().messageId());
            for (int i = 0; i < topics.size(); i++) {
                unsubAck.addReasonCode((short) 0x00);
            }
            ctx.writeAndFlush(unsubAck.build());
        } else {
            ctx.writeAndFlush(MqttMessageBuilders.unsubAck().packetId(message.variableHeader().messageId()).build());
        }
        SessionState unsubState = sessionStateManager.get(clientId);
        if (unsubState != null && unsubState.isPersistent()) {
            persistSessionSnapshot(clientId, unsubState.sessionExpiryIntervalSeconds(), 0L);
        }
        scheduleClientSubscriptionsSync(clientId);
        if (isTracingEnabled() && topics != null) {
            String unsubIp = resolveClientIp(ctx.channel());
            String unsubUser = sessionRegistry.get(clientId).map(ClientSession::username).orElse("");
            for (String topicFilter : topics) {
                traceEvent("INFO", "mqtt_unsubscribed", clientId, unsubIp, unsubUser, topicFilter, 0, false, null, "");
            }
        }
        LOG.fine(() -> "[UNSUBSCRIBE] clientId=" + clientId + ", topics=" + topics);
    }

    private void handlePublish(ChannelHandlerContext ctx, MqttPublishMessage message) {
        PreparedPublish preparedPublish = preparePublish(ctx, message);
        if (preparedPublish == null) {
            return;
        }
        PublishContext publishContext = preparedPublish.context();
        ChannelTaskSequencer sequencer = ctx.channel().hasAttr(PUBLISH_TASK_SEQUENCER)
            ? ctx.channel().attr(PUBLISH_TASK_SEQUENCER).get()
            : null;
        if (sequencer == null || sequencer.isIdle()) {
            AclDecision fastDecision;
            try {
                fastDecision = tryAuthorizePublishFast(preparedPublish.session(), publishContext);
            } catch (Throwable throwable) {
                completePublishAfterAcl(ctx, publishContext, null, throwable);
                return;
            }
            if (fastDecision != null) {
                completePublishAfterAcl(ctx, publishContext, fastDecision, null);
                return;
            }
        }
        publishSequencer(ctx.channel()).submit(() -> {
            AclDecision fastDecision;
            try {
                fastDecision = tryAuthorizePublishFast(preparedPublish.session(), publishContext);
            } catch (Throwable throwable) {
                return executeOnEventLoopIfNeeded(
                    ctx,
                    () -> completePublishAfterAcl(ctx, publishContext, null, throwable)
                ).whenComplete((ignored, err) -> publishContext.payload().release());
            }
            if (fastDecision != null) {
                return executeOnEventLoopIfNeeded(
                    ctx,
                    () -> completePublishAfterAcl(ctx, publishContext, fastDecision, null)
                ).whenComplete((ignored, err) -> publishContext.payload().release());
            }
            return authorizePublishAsync(preparedPublish.session(), publishContext)
                .handle(PublishAclEvaluation::new)
                .thenCompose(result -> executeOnEventLoop(
                    ctx,
                    () -> completePublishAfterAcl(ctx, publishContext, result.decision(), result.error())
                ))
                .whenComplete((ignored, err) -> publishContext.payload().release());
        });
    }

    /**
     * Returns protocol acknowledgements when ACL denies a publish.
     */
    private void handleDeniedPublish(ChannelHandlerContext ctx, String clientId, String topic, int qos, int packetId) {
        LOG.warning(() -> "[ACL] publish denied clientId=" + clientId + ", topic=" + topic);
        if (qos == 1) {
            ctx.writeAndFlush(MqttMessageBuilders.pubAck().packetId(packetId).build());
            return;
        }
        if (qos == 2) {
            ctx.writeAndFlush(MqttPacketFactory.buildPubRecMessage(packetId));
        }
    }

    /**
     * Stores inbound QoS2 PUBLISH and replies with PUBREC.
     */
    private void handleInboundQos2Publish(
        ChannelHandlerContext ctx,
        String clientId,
        String topic,
        byte[] payload,
        int packetId,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        inflightManager.saveInboundQos2(clientId, packetId, topic, payload, retain, expireAtMs, mqtt5Properties);
        ctx.writeAndFlush(MqttPacketFactory.buildPubRecMessage(packetId));
    }

    /**
     * Handles the application-level publish path.
     *
     * <p>QoS0 and QoS1 publish directly. QoS2 enters here later when PUBREL arrives.</p>
     */
    private void processApplicationPublish(String clientId, String topic, RoutablePayload payload, int qos, boolean retain) {
        processApplicationPublish(clientId, topic, payload, qos, retain, 0L, MqttProperties.NO_PROPERTIES);
    }

    private void processApplicationPublish(
        String clientId,
        String topic,
        RoutablePayload payload,
        int qos,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        processApplicationPublish(clientId, topic, payload, qos, retain, expireAtMs, mqtt5Properties, true);
    }

    private void processApplicationPublish(
        String clientId,
        String topic,
        RoutablePayload payload,
        int qos,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties,
        boolean evaluateRules
    ) {
        RuleEngine engine = evaluateRules ? this.ruleEngine : null;
        boolean ruleActive = engine != null && engine.hasEnabledRules();
        boolean needBytes = (retain && retainedEnabled) || shouldBridgeTopic(topic) || ruleActive;
        byte[] materialized = needBytes ? payload.toBytes() : null;
        if (retain && retainedEnabled) {
            // The retained command is what applies the message on every node (this one included) and
            // keeps its expiry; the direct write covers the standalone case when replication is off.
            if (expireAtMs > 0L && materialized != null) {
                retainedMessageStore.saveOrRemove(new RetainedMessage(topic, materialized, qos, true, expireAtMs));
            }
            retainedCommandReplicator.submitRetainedWithClusterSync(topic, materialized, qos, expireAtMs);
        }
        publishRouter.routeMessage(clientId, topic, payload, qos, retain, expireAtMs, mqtt5Properties);
        if (ruleActive) {
            engine.onPublish(new RuleMessage(
                clientId,
                resolveUsername(clientId),
                topic,
                materialized,
                qos,
                retain,
                System.currentTimeMillis(),
                extractUserPropertyMap(mqtt5Properties)
            ));
        }
        if (shouldBridgeTopic(topic)) {
            messageBridge.publish(new BridgeMessage(
                clientId,
                topic,
                materialized != null ? materialized : payload.toBytes(),
                qos,
                retain,
                System.currentTimeMillis()
            ));
        }
    }

    private String resolveUsername(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return null;
        }
        ClientSession session = sessionRegistry.get(clientId).orElse(null);
        return session == null ? null : session.username();
    }

    private static Map<String, String> extractUserPropertyMap(MqttProperties properties) {
        if (!hasAnyProperty(properties)) {
            return Collections.emptyMap();
        }
        @SuppressWarnings("rawtypes")
        List<? extends MqttProperties.MqttProperty> userProps =
            properties.getProperties(MqttProperties.MqttPropertyType.USER_PROPERTY.value());
        if (userProps == null || userProps.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new HashMap<>(userProps.size());
        for (MqttProperties.MqttProperty<?> prop : userProps) {
            if (prop instanceof MqttProperties.UserProperty userProp) {
                map.put(userProp.value().key, userProp.value().value);
            }
        }
        return map;
    }

    private PreparedPublish preparePublish(ChannelHandlerContext ctx, MqttPublishMessage message) {
        String clientId = currentClientId(ctx.channel());
        if (clientId == null) {
            ctx.close();
            return null;
        }
        String topic = message.variableHeader().topicName();
        MqttProperties publishProps = message.variableHeader().properties();
        TopicAliasTable aliasTable = ctx.channel().attr(TOPIC_ALIAS_TABLE).get();
        if (aliasTable != null) {
            int alias = readIntProperty(publishProps, MqttProperties.MqttPropertyType.TOPIC_ALIAS, 0);
            try {
                topic = aliasTable.bindOrResolve(alias, topic);
            } catch (TopicAliasTable.TopicAliasException aliasEx) {
                LOG.fine(() -> "[PUBLISH][ALIAS] clientId=" + clientId + ", error=" + aliasEx.getMessage());
                ctx.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(aliasEx.reasonCode()))
                    .addListener(future -> ctx.close());
                return null;
            }
        }
        if (topic.isEmpty()) {
            // MQTT-3.3.2-1: a topic name is at least one character long; only an unbound alias yields "".
            LOG.warning(() -> "[PUBLISH] empty topic name, closing clientId=" + clientId);
            rejectProtocolError(ctx, clientId);
            return null;
        }
        int qos = normalizeQos(message.fixedHeader().qosLevel().value());
        int packetId = message.variableHeader().packetId();
        if (rejectInvalidPublishPacketId(ctx, clientId, qos, packetId)) {
            return null;
        }
        if (isPublishRateLimited(ctx, clientId, qos, packetId, topic)) {
            return null;
        }
        ClientSession session = requirePublishSession(ctx, clientId);
        if (session == null) {
            return null;
        }
        long expireAtMs = extractMessageExpiryAtMs(publishProps);
        MqttProperties forwardableProps = extractForwardablePublishProperties(publishProps);
        PublishContext publishContext = new PublishContext(
            clientId,
            session.username(),
            topic,
            RoutablePayload.retainSlice(message.payload()),
            qos,
            capByMaxQos(qos),
            packetId,
            message.fixedHeader().isRetain(),
            expireAtMs,
            forwardableProps,
            System.nanoTime()
        );
        return new PreparedPublish(session, publishContext);
    }

    private boolean rejectInvalidPublishPacketId(
        ChannelHandlerContext ctx,
        String clientId,
        int qos,
        int packetId
    ) {
        if (qos <= 0 || packetId > 0) {
            return false;
        }
        LOG.warning(() -> "[PUBLISH] invalid packetId clientId=" + clientId + ", qos=" + qos);
        ctx.close();
        return true;
    }

    private ClientSession requirePublishSession(ChannelHandlerContext ctx, String clientId) {
        Optional<ClientSession> sessionOptional = sessionRegistry.get(clientId);
        if (sessionOptional.isPresent()) {
            return sessionOptional.get();
        }
        ctx.close();
        return null;
    }

    private void handlePubAck(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        inflightManager.onPubAck(clientId, packetId);
    }

    /**
     * QoS2 phase 2: reply with PUBREL after PUBREC and wait for PUBCOMP before clearing state.
     */
    private void handlePubRec(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        if (inflightManager.onPubRec(clientId, packetId)) {
            ctx.writeAndFlush(MqttPacketFactory.buildPubRelMessage(packetId));
        }
    }

    /**
     * QoS2 phase 3: process the application publish after PUBREL and then reply with PUBCOMP.
     */
    private void handlePubRel(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        BrokerInflightManager.InboundQos2ReleaseDecision decision = inflightManager.onPubRel(clientId, packetId);
        if (decision.shouldProcess()) {
            InboundQos2Publish publish = decision.publish();
            // QoS2 application publish
            RoutablePayload routablePayload = RoutablePayload.fromBytes(publish.payload());
            try {
                // The message keeps the expiry and MQTT 5 properties it arrived with.
                processApplicationPublish(
                    clientId,
                    publish.topic(),
                    routablePayload,
                    capByMaxQos(MqttQoS.EXACTLY_ONCE.value()),
                    publish.retain(),
                    publish.expireAtMs(),
                    publish.mqtt5Properties()
                );
            } finally {
                routablePayload.release();
            }
            inflightManager.markInboundQos2Completed(clientId, packetId);
        }
        boolean mqtt5 = isMqtt5Session(clientId);
        if (decision.isMissing() && mqtt5) {
            // MQTT-4.3.3-6: a PUBREL for an unknown packet id is answered with reason 0x92, not 0x00.
            ctx.writeAndFlush(MqttPacketFactory.buildMqtt5PubComp(packetId, PACKET_IDENTIFIER_NOT_FOUND));
            return;
        }
        ChannelFuture future = ctx.writeAndFlush(MqttPacketFactory.buildPubCompMessage(packetId));
        if (decision.shouldCleanupAfterAck()) {
            future.addListener(writeFuture -> {
                if (writeFuture.isSuccess()) {
                    inflightManager.removeInboundQos2(clientId, packetId);
                }
            });
        }
    }

    /**
     * QoS2 phase 4: clear outbound inflight state after PUBCOMP.
     */
    private void handlePubComp(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        inflightManager.onPubComp(clientId, packetId);
    }

    private void handleDisconnectPacket(ChannelHandlerContext ctx, MqttMessage message) {
        boolean graceful = true;
        String clientId = currentClientId(ctx.channel());
        if (message.variableHeader() instanceof MqttReasonCodeAndPropertiesVariableHeader header) {
            if (header.reasonCode() == DISCONNECT_WITH_WILL_REASON_CODE) {
                graceful = false;
            }
            if (clientId != null && hasAnyProperty(header.properties())) {
                MqttProperties.MqttProperty<?> expiryProp = header.properties().getProperty(
                    MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value()
                );
                if (expiryProp != null && expiryProp.value() instanceof Integer seconds) {
                    sessionStateManager.updateSessionExpiry(clientId, Math.max(0L, Integer.toUnsignedLong(seconds)));
                }
            }
        }
        ctx.channel().attr(GRACEFUL_DISCONNECT).set(graceful);
        final boolean isGraceful = graceful;
        LOG.fine(() -> "[DISCONNECT] clientId=" + clientId + ", graceful=" + isGraceful);
        ctx.close();
    }

    private WillMessage buildWillMessage(MqttConnectMessage connectMessage, boolean mqtt5) {
        if (!connectMessage.variableHeader().isWillFlag()) {
            return null;
        }
        String topic = connectMessage.payload().willTopic();
        if (topic == null || topic.isBlank()) {
            return null;
        }
        byte[] payload = connectMessage.payload().willMessageInBytes();
        if (payload == null) {
            payload = new byte[0];
        }
        int qos = capByMaxQos(normalizeQos(connectMessage.variableHeader().willQos()));
        boolean retain = connectMessage.variableHeader().isWillRetain();
        long willDelaySeconds = 0L;
        long messageExpirySeconds = 0L;
        if (mqtt5) {
            MqttProperties willProps = connectMessage.payload().willProperties();
            willDelaySeconds = readLongProperty(willProps, MqttProperties.MqttPropertyType.WILL_DELAY_INTERVAL, 0L);
            messageExpirySeconds = readLongProperty(willProps, MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL, 0L);
        }
        return new WillMessage(topic, payload.clone(), qos, retain, willDelaySeconds, messageExpirySeconds);
    }

    private WillMessage resolveWillMessage(Channel channel, String clientId) {
        WillMessage willMessage = channel.attr(WILL_MESSAGE).get();
        if (willMessage == null && clientId != null && !clientId.isBlank()) {
            willMessage = willMessageStore.get(clientId).orElse(null);
        }
        return willMessage;
    }

    private boolean isWillPayloadTooLarge(MqttConnectMessage connectMessage) {
        if (connectMessage == null || connectMessage.payload() == null || !connectMessage.variableHeader().isWillFlag()) {
            return false;
        }
        byte[] payload = connectMessage.payload().willMessageInBytes();
        int payloadLength = payload == null ? 0 : payload.length;
        return payloadLength > maxWillPayloadBytes;
    }

    private void publishInternal(String sourceClientId, String topic, byte[] payload, int qos, boolean retain) {
        publishInternal(sourceClientId, topic, payload, qos, retain, 0L, MqttProperties.NO_PROPERTIES);
    }

    private void publishInternal(
        String sourceClientId,
        String topic,
        byte[] payload,
        int qos,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        RoutablePayload routablePayload = RoutablePayload.fromBytes(payload);
        try {
            processApplicationPublish(sourceClientId, topic, routablePayload, qos, retain, expireAtMs, mqtt5Properties);
        } finally {
            routablePayload.release();
        }
    }

    /**
     * Publishes an internal system topic, mainly for dashboard and other control-plane consumers.
     */
    public void publishSystemTopic(String topic, byte[] payload) {
        if (closed.get() || topic == null || topic.isBlank() || payload == null) {
            return;
        }
        publishInternal(
            "system",
            topic,
            payload,
            MqttQoS.AT_MOST_ONCE.value(),
            false
        );
    }

    /**
     * Cluster entrypoint for messages already dispatched by another node.
     *
     * <p>Remote deliveries only fan out to local subscribers and never dispatch
     * again, which prevents routing loops.</p>
     */
    public void onClusterPublish(String topic, byte[] payload, int publishQos, boolean includeNormal, Set<String> sharedGroups) {
        if (closed.get()) {
            return;
        }
        publishRouter.onClusterPublish(topic, payload, publishQos, includeNormal, sharedGroups);
    }

    /**
     * Replays retained messages in batches to reduce flush frequency during SUBSCRIBE.
     */
    private void replayRetainedBatch(Channel channel, Set<String> topicFilters) {
        if (channel == null || !channel.isActive() || topicFilters == null || topicFilters.isEmpty()) {
            return;
        }
        for (String topicFilter : topicFilters) {
            if (topicFilter == null || topicFilter.isBlank()) {
                continue;
            }
            List<RetainedMessage> retainedMessages = retainedMessageStore.findByTopicFilter(topicFilter);
            for (RetainedMessage retained : retainedMessages) {
                // MQTT-3.8.3-4: QoS is min(publication QoS, granted QoS); the router also applies Receive
                // Maximum and Maximum Packet Size, and keeps the RETAIN flag for a retained replay.
                publishRouter.replayRetained(currentClientId(channel), retained);
            }
        }
    }

    private void rejectConnection(ChannelHandlerContext ctx, MqttConnectReturnCode returnCode, boolean mqtt5) {
        MqttMessageBuilders.ConnAckBuilder builder = MqttMessageBuilders.connAck()
            .sessionPresent(false)
            .returnCode(returnCode);
        if (mqtt5) {
            builder.properties(MqttProperties.NO_PROPERTIES);
        }
        ctx.writeAndFlush(builder.build()).addListener(future -> ctx.close());
    }

    private MqttVersion resolveMqttVersion(MqttConnectMessage message) {
        if (message == null || message.variableHeader() == null) {
            return null;
        }
        try {
            return MqttVersion.fromProtocolNameAndLevel(
                message.variableHeader().name(),
                (byte) message.variableHeader().version()
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Session Expiry Interval is an unsigned 32-bit value and 0xFFFFFFFF means "never expires". The
     * decoder yields it as a signed int (-1), so it has to be widened unsigned; clamping it to 0 used to
     * destroy the session, its subscriptions and queued messages on the first disconnect.
     */
    private long resolveSessionExpiryIntervalSeconds(MqttConnectMessage message) {
        if (message == null || message.variableHeader() == null) {
            return SESSION_EXPIRY_IMMEDIATE;
        }
        MqttProperties properties = message.variableHeader().properties();
        if (properties == null) {
            return SESSION_EXPIRY_IMMEDIATE;
        }
        return readLongProperty(
            properties,
            MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL,
            SESSION_EXPIRY_IMMEDIATE
        );
    }

    private boolean shouldClearSessionState(boolean cleanStart, long sessionExpirySeconds) {
        return cleanStart || sessionExpirySeconds == SESSION_EXPIRY_IMMEDIATE;
    }

    private MqttProperties buildConnAckProperties(PendingConnectContext connectContext) {
        MqttProperties properties = new MqttProperties();
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value(),
            (int) Math.max(0L, Math.min(Integer.MAX_VALUE, connectContext.sessionExpirySeconds()))
        ));
        if (connectContext.serverAssignedClientId()) {
            properties.add(new MqttProperties.StringProperty(
                MqttProperties.MqttPropertyType.ASSIGNED_CLIENT_IDENTIFIER.value(),
                connectContext.clientId()
            ));
        }
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.TOPIC_ALIAS_MAXIMUM.value(),
            DEFAULT_TOPIC_ALIAS_MAXIMUM
        ));
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.RECEIVE_MAXIMUM.value(),
            SessionState.DEFAULT_RECEIVE_MAXIMUM
        ));
        if (maxAllowedQos < 2) {
            properties.add(new MqttProperties.IntegerProperty(
                MqttProperties.MqttPropertyType.MAXIMUM_QOS.value(),
                maxAllowedQos
            ));
        }
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.RETAIN_AVAILABLE.value(),
            retainedEnabled ? 1 : 0
        ));
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.WILDCARD_SUBSCRIPTION_AVAILABLE.value(),
            1
        ));
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER_AVAILABLE.value(),
            1
        ));
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.SHARED_SUBSCRIPTION_AVAILABLE.value(),
            1
        ));
        return properties;
    }

    private static int extractSubscriptionIdentifier(MqttSubscribeMessage message) {
        if (message == null || message.idAndPropertiesVariableHeader() == null) {
            return 0;
        }
        return readIntProperty(
            message.idAndPropertiesVariableHeader().properties(),
            MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER,
            0
        );
    }

    private static long extractMessageExpiryAtMs(MqttProperties properties) {
        long seconds = readLongProperty(properties, MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL, 0L);
        if (seconds <= 0L) {
            return 0L;
        }
        long maxSeconds = (Long.MAX_VALUE - System.currentTimeMillis()) / 1000L;
        return seconds >= maxSeconds ? Long.MAX_VALUE : System.currentTimeMillis() + seconds * 1000L;
    }

    private static MqttProperties extractForwardablePublishProperties(MqttProperties source) {
        if (!hasAnyProperty(source)) {
            return MqttProperties.NO_PROPERTIES;
        }
        MqttProperties filtered = null;
        for (MqttProperties.MqttProperty<?> prop : source.listAll()) {
            int id = prop.propertyId();
            if (id == MqttProperties.MqttPropertyType.USER_PROPERTY.value()
                || id == MqttProperties.MqttPropertyType.PAYLOAD_FORMAT_INDICATOR.value()
                || id == MqttProperties.MqttPropertyType.CONTENT_TYPE.value()
                || id == MqttProperties.MqttPropertyType.RESPONSE_TOPIC.value()
                || id == MqttProperties.MqttPropertyType.CORRELATION_DATA.value()) {
                if (filtered == null) {
                    filtered = new MqttProperties();
                }
                filtered.add(prop);
            }
        }
        return filtered == null ? MqttProperties.NO_PROPERTIES : filtered;
    }

    private static boolean hasAnyProperty(MqttProperties properties) {
        return properties != null && (!properties.isEmpty() || !properties.listAll().isEmpty());
    }

    private static int readIntProperty(
        MqttProperties properties,
        MqttProperties.MqttPropertyType type,
        int defaultValue
    ) {
        if (!hasAnyProperty(properties)) {
            return defaultValue;
        }
        MqttProperties.MqttProperty<?> prop = properties.getProperty(type.value());
        if (prop != null && prop.value() instanceof Integer value) {
            return value;
        }
        return defaultValue;
    }

    private static long readLongProperty(
        MqttProperties properties,
        MqttProperties.MqttPropertyType type,
        long defaultValue
    ) {
        if (!hasAnyProperty(properties)) {
            return defaultValue;
        }
        MqttProperties.MqttProperty<?> prop = properties.getProperty(type.value());
        if (prop != null && prop.value() instanceof Integer value) {
            return Integer.toUnsignedLong(value);
        }
        if (prop != null && prop.value() instanceof Long value) {
            return Math.max(0L, value);
        }
        return defaultValue;
    }

    private String currentClientId(Channel channel) {
        String clientId = channel.attr(CLIENT_ID).get();
        if (clientId == null || clientId.isBlank()) {
            return null;
        }
        return clientId;
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }

    private void syncClientSubscriptionsForAdmin(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        try {
            List<String> topics = new ArrayList<>(subscriptionRegistry.findSubscriptions(clientId).keySet());
            adminReporter.upsertClientSubscriptions(clientId, topics);
        } catch (Exception exception) {
            LOG.warning("[ADMIN] sync subscriptions failed, clientId=" + clientId + ", error=" + exception.getMessage());
        }
    }

    /**
     * Debounces admin subscription synchronization to avoid sending a full snapshot after every SUB/UNSUB.
     */
    private void scheduleClientSubscriptionsSync(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        long deadline = System.currentTimeMillis() + ADMIN_SUBSCRIPTIONS_SYNC_DEBOUNCE_MS;
        adminSubscriptionsSyncDeadlineByClient.put(clientId, deadline);
        try {
            maintenanceExecutor.schedule(
                    () -> trySyncClientSubscriptionsIfDue(clientId, deadline),
                    ADMIN_SUBSCRIPTIONS_SYNC_DEBOUNCE_MS,
                    TimeUnit.MILLISECONDS
            );
        } catch (RejectedExecutionException ignored) {
        }
    }

    private void trySyncClientSubscriptionsIfDue(String clientId, long expectedDeadline) {
        Long latest = adminSubscriptionsSyncDeadlineByClient.get(clientId);
        if (latest == null || latest != expectedDeadline) {
            return;
        }
        adminSubscriptionsSyncDeadlineByClient.remove(clientId, latest);
        syncClientSubscriptionsForAdmin(clientId);
    }

    private String resolveClientIp(Channel channel) {
        return eventPublisher.resolveClientIp(channel);
    }

    /**
     * Bridge topic selection rules:
     * 1. When topic filters exist, only bridge matched topics.
     * 2. Without topic filters, bridge all non-dashboard topics.
     */
    private boolean shouldBridgeTopic(String topic) {
        if (!bridgeEnabled) {
            return false;
        }
        if (topic == null || topic.isBlank()) {
            return false;
        }
        if (bridgeTopicFilters.isEmpty()) {
            return !topic.startsWith(DASHBOARD_TOPIC_PREFIX);
        }
        for (String filter : bridgeTopicFilters) {
            if (TopicMatcher.matches(filter, topic)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> parseBridgeTopicFilters(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        List<String> filters = new ArrayList<>();
        for (String token : raw.split(",")) {
            if (token == null) {
                continue;
            }
            String filter = token.trim();
            if (!filter.isBlank()) {
                filters.add(filter);
            }
        }
        return filters.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(filters);
    }

    /**
     * Re-announces every topic filter that still has a local subscriber to the cluster route table.
     * Called after a metadata RESET: the Core's snapshot may predate this node's own subscriptions
     * (after a Core restart, or after this node's routes were cleaned up while it was unreachable),
     * and persistent-session clients do not re-SUBSCRIBE, so nobody else would restore them.
     * Registration is idempotent; the coalescing submitter bounds the traffic.
     */
    public void reregisterGlobalRoutes() {
        if (closed.get()) {
            return;
        }
        Set<String> topicFilters = subscriptionRegistry.topicFilters();
        for (String topicFilter : topicFilters) {
            applyGlobalRegisterAfterLocal(topicFilter);
        }
        if (!topicFilters.isEmpty()) {
            int count = topicFilters.size();
            LOG.info(() -> "[CLUSTER] re-announced " + count + " local topic filter(s) after metadata reset");
        }
    }

    private void applyGlobalRegisterAfterLocal(String topicFilter) {
        if (globalSubscriptionRegistry == null || topicFilter == null || topicFilter.isBlank()) {
            return;
        }
        SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
        String normalized = SharedSubscription.normalizeTopicFilter(topicFilter);
        String group = shared == null ? null : shared.group();
        submitMetadataCommand(new MetadataCommand(
            SUBSCRIPTION_NAMESPACE,
            OP_REGISTER,
            normalized,
            group,
            nodeId
        ), "global-register topicFilter=" + topicFilter);
    }

    private void applyGlobalUnregisterAfterLocal(String topicFilter) {
        if (globalSubscriptionRegistry == null || topicFilter == null || topicFilter.isBlank()) {
            return;
        }
        SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
        String normalized = SharedSubscription.normalizeTopicFilter(topicFilter);
        String group = shared == null ? null : shared.group();
        submitMetadataCommand(new MetadataCommand(
            SUBSCRIPTION_NAMESPACE,
            OP_UNREGISTER,
            normalized,
            group,
            nodeId
        ), "global-unregister topicFilter=" + topicFilter);
    }

    /**
     * Applies the local-online event after CONNECT succeeds so the cluster can enforce one session per clientId.
     */
    private void applyGlobalClientOnlineAfterLocalConnect(String clientId, long connectedAtMs) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        submitMetadataCommand(new MetadataCommand(
            SESSION_NAMESPACE,
            OP_ONLINE,
            clientId,
            String.valueOf(Math.max(0L, connectedAtMs)),
            nodeId
        ), "session-online clientId=" + clientId);
    }

    private void applyGlobalClientAuthCacheEvictAfterDisconnect(String clientId, String username) {
        if ((clientId == null || clientId.isBlank()) && (username == null || username.isBlank())) {
            return;
        }
        submitMetadataCommand(new MetadataCommand(
            SESSION_NAMESPACE,
            OP_AUTH_CACHE_EVICT,
            clientId == null ? "" : clientId,
            username == null ? "" : username,
            nodeId
        ), "auth-cache-evict clientId=" + clientId);
    }

    /**
     * Releases the handler's executors and timers. Callers must stop the network endpoints (and wait for
     * their event loops to terminate) before invoking this, so that no protocol callback is in flight;
     * any callback that still arrives afterwards is dropped by the {@code closed} guard instead of
     * reaching a released dependency.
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
            inflightManager.close();
            timerWheel.stop();
        }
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
            cleanupRateLimitState();
        } catch (Exception exception) {
            LOG.warning("[RATE_LIMIT] cleanup task failed: " + exception.getMessage());
        }
    }

    /**
     * Enqueues one metadata command into the dedicated asynchronous submitter.
     */
    private void submitMetadataCommand(MetadataCommand command, String context) {
        metadataCommandSubmitter.submitAsync(command, context);
    }

    private CompletableFuture<AuthResult> authenticateConnectAsync(PendingConnectContext connectContext) {
        return connectAuthExecutor.submitAsync(() ->
            clientAuthenticator.authenticateAsync(
                connectContext.clientId(),
                connectContext.username(),
                connectContext.password()
            )
        );
    }

    private AclDecision tryAuthorizePublishFast(ClientSession session, PublishContext publishContext) {
        if (isClientPublishForbidden(publishContext.topic()) || isDashboardSession(session.clientId(), session.superuser())) {
            return AclDecision.DENY;
        }
        if (session.superuser()) {
            return AclDecision.ALLOW;
        }
        return aclAuthorizer.tryAuthorizeFast(new AclRequest(
            publishContext.clientId(),
            publishContext.username(),
            publishContext.topic(),
            AclAction.PUBLISH
        ));
    }

    private CompletableFuture<AclDecision> authorizePublishAsync(ClientSession session, PublishContext publishContext) {
        if (isClientPublishForbidden(publishContext.topic()) || isDashboardSession(session.clientId(), session.superuser())) {
            return CompletableFuture.completedFuture(AclDecision.DENY);
        }
        if (session.superuser()) {
            return CompletableFuture.completedFuture(AclDecision.ALLOW);
        }
        AclRequest request = new AclRequest(
            publishContext.clientId(),
            publishContext.username(),
            publishContext.topic(),
            AclAction.PUBLISH
        );
        return authorizeAclAsync(request);
    }

    /**
     * The admin console's live-data connection authenticates with a scoped token and connects as
     * {@code admin-<random>}. Its superuser powers are limited to the dashboard feed: it may subscribe
     * below {@code $SYS/dashboard/} and nothing else, and it never publishes.
     */
    private static boolean isDashboardSession(String clientId, boolean superuser) {
        return superuser && clientId != null && clientId.startsWith(DASHBOARD_CLIENT_ID_PREFIX);
    }

    private static boolean isDashboardFeedTopic(String topic) {
        return topic != null && topic.startsWith(DASHBOARD_TOPIC_PREFIX);
    }

    /**
     * Clients never publish to server-owned topics: {@code $SYS/} carries broker telemetry (a client
     * could otherwise forge the dashboard feed) and {@code $share/} is only a subscription namespace.
     * This holds even for superusers, which is why it is checked before the superuser short-circuit.
     */
    private static boolean isClientPublishForbidden(String topic) {
        return topic != null && (topic.startsWith("$SYS/") || topic.startsWith("$share/"));
    }

    private CompletableFuture<AclDecision> authorizeAclAsync(AclRequest request) {
        return publishAclExecutor.submitAsync(() -> aclAuthorizer.authorizeAsync(request));
    }

    private void completeConnectAfterAuth(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        Throwable error
    ) {
        if (!ctx.channel().isActive()) {
            ctx.channel().attr(CONNECT_IN_PROGRESS).set(false);
            return;
        }
        long authDurationNanos = System.nanoTime() - connectContext.authStartedAtNanos();
        if (handleFailedConnectAuthentication(ctx, connectContext, authResult, error, authDurationNanos)) {
            ctx.channel().attr(CONNECT_IN_PROGRESS).set(false);
            return;
        }
        if (connectContext.willMessage() == null) {
            ctx.channel().attr(CONNECT_IN_PROGRESS).set(false);
            finalizeSuccessfulConnect(ctx, connectContext, authResult, authDurationNanos);
            return;
        }
        if (isClientPublishForbidden(connectContext.willMessage().topic())) {
            ctx.channel().attr(CONNECT_IN_PROGRESS).set(false);
            refuseWillTopic(ctx, connectContext, "will topic is reserved for the broker", null);
            return;
        }
        if (authResult.superuser()) {
            ctx.channel().attr(CONNECT_IN_PROGRESS).set(false);
            finalizeSuccessfulConnect(ctx, connectContext, authResult, authDurationNanos);
            return;
        }
        authorizeWillPublish(ctx, connectContext, authResult, authDurationNanos);
    }

    /**
     * A will is published when the client is already gone, so it never passes the regular publish ACL
     * path. Its topic is therefore authorized at CONNECT time and the connection is refused when the
     * client may not publish there; otherwise any client could inject into arbitrary topics, including
     * system topics, just by registering a will. The channel stays in the "connect in progress" state
     * until the check completes so that no other packet is processed before the CONNACK.
     */
    private void authorizeWillPublish(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos
    ) {
        AclRequest request = new AclRequest(
            connectContext.clientId(),
            connectContext.username(),
            connectContext.willMessage().topic(),
            AclAction.PUBLISH
        );
        AclDecision fastDecision;
        try {
            fastDecision = aclAuthorizer.tryAuthorizeFast(request);
        } catch (Throwable throwable) {
            completeConnectAfterWillAcl(ctx, connectContext, authResult, authDurationNanos, null, throwable);
            return;
        }
        if (fastDecision != null) {
            completeConnectAfterWillAcl(ctx, connectContext, authResult, authDurationNanos, fastDecision, null);
            return;
        }
        authorizeAclAsync(request).whenComplete((decision, error) ->
            executeOnEventLoop(
                ctx,
                () -> completeConnectAfterWillAcl(ctx, connectContext, authResult, authDurationNanos, decision, error)
            )
        );
    }

    private void completeConnectAfterWillAcl(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos,
        AclDecision decision,
        Throwable error
    ) {
        ctx.channel().attr(CONNECT_IN_PROGRESS).set(false);
        if (!ctx.channel().isActive()) {
            return;
        }
        if (error == null && decision == AclDecision.ALLOW) {
            finalizeSuccessfulConnect(ctx, connectContext, authResult, authDurationNanos);
            return;
        }
        refuseWillTopic(ctx, connectContext, "will topic not authorized", error);
    }

    /** Rejects a CONNECT whose will topic the client must not publish to (v3: not authorized, v5: 0x87). */
    private void refuseWillTopic(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        String reason,
        Throwable error
    ) {
        String willTopic = connectContext.willMessage().topic();
        if (isTracingEnabled()) {
            traceEvent("WARN", "mqtt_connect_failed", connectContext.clientId(), connectContext.clientIp(),
                connectContext.username(), willTopic, 0, false, null,
                "reason=" + reason.replace(' ', '_') + " error=" + (error == null ? "" : error.getMessage()));
        }
        if (error != null) {
            LOG.log(Level.WARNING, "[CONNECT] will ACL check failed clientId=" + connectContext.clientId()
                + ", willTopic=" + willTopic, error);
        } else {
            LOG.warning("[CONNECT] refused (" + reason + ") clientId=" + connectContext.clientId()
                + ", username=" + connectContext.username() + ", willTopic=" + willTopic);
        }
        rejectConnection(
            ctx,
            connectContext.mqtt5()
                ? MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED_5
                : MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED,
            connectContext.mqtt5()
        );
    }

    private void completePublishAfterAcl(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        AclDecision decision,
        Throwable error
    ) {
        try {
            if (!ctx.channel().isActive()) {
                return;
            }
            long aclDurationNanos = System.nanoTime() - publishContext.aclStartedAtNanos();
            if (handlePublishAclError(ctx, publishContext, error, aclDurationNanos)) {
                return;
            }
            if (handlePublishAclDeny(ctx, publishContext, decision, aclDurationNanos)) {
                return;
            }
            completeAuthorizedPublish(ctx, publishContext, aclDurationNanos);
        } finally {
            publishContext.payload().release();
        }
    }

    private boolean handleFailedConnectAuthentication(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        Throwable error,
        long authDurationNanos
    ) {
        if (error == null && authResult != null && authResult.decision() == AuthDecision.ALLOW) {
            return false;
        }
        if (error != null) {
            securityPipelineMetrics.recordConnectAuthError(authDurationNanos, connectContext.clientId(), error);
            if (isTracingEnabled()) {
                traceEvent("WARN", "mqtt_connect_failed", connectContext.clientId(), connectContext.clientIp(),
                    connectContext.username(), "", 0, false, null, "reason=auth_error error=" + error.getMessage());
            }
            LOG.log(Level.WARNING, "[CONNECT] async auth failed clientId=" + connectContext.clientId(), error);
        } else {
            securityPipelineMetrics.recordConnectAuthFailure(authDurationNanos, connectContext.clientId());
            if (isTracingEnabled()) {
                traceEvent("WARN", "mqtt_connect_failed", connectContext.clientId(), connectContext.clientIp(),
                    connectContext.username(), "", 0, false, null, "reason=auth_failed");
            }
            LOG.warning("[CONNECT] auth failed clientId=" + connectContext.clientId()
                + ", username=" + connectContext.username());
        }
        rejectConnection(
            ctx,
            connectContext.mqtt5()
                ? MqttConnectReturnCode.CONNECTION_REFUSED_BAD_USERNAME_OR_PASSWORD
                : MqttConnectReturnCode.CONNECTION_REFUSED_BAD_USER_NAME_OR_PASSWORD,
            connectContext.mqtt5()
        );
        return true;
    }

    private void finalizeSuccessfulConnect(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos
    ) {
        synchronized (sessionLifecycleLock(connectContext.clientId())) {
            finalizeSuccessfulConnectLocked(ctx, connectContext, authResult, authDurationNanos);
        }
    }

    /** Must be called with the client's lifecycle lock held; see {@link #onDisconnect(Channel)}. */
    private void finalizeSuccessfulConnectLocked(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos
    ) {
        securityPipelineMetrics.recordConnectAuthSuccess(authDurationNanos, connectContext.clientId());
        supersedePreviousSession(connectContext.clientId());
        Optional<PersistentSessionStore.PersistedSession> persistedSession = Optional.empty();
        if (connectContext.cleanStart()) {
            persistentSessionStore.delete(connectContext.clientId());
        } else {
            persistedSession = persistentSessionStore.load(connectContext.clientId());
        }
        boolean sessionPresent = persistedSession.isPresent() || hasPersistedSession(connectContext);
        if (persistedSession.isPresent()) {
            restorePersistedSubscriptions(connectContext.clientId(), persistedSession.get());
        }
        sessionStateManager.onConnect(
            connectContext.clientId(),
            connectContext.cleanStart(),
            connectContext.sessionExpirySeconds(),
            connectContext.receiveMaximum(),
            connectContext.maxPacketSize()
        );
        if (!connectContext.cleanStart() || connectContext.sessionExpirySeconds() > 0L) {
            persistSessionSnapshot(connectContext.clientId(), connectContext.sessionExpirySeconds(), 0L);
        }
        prepareConnectedChannel(ctx.channel(), connectContext);
        updateChannelIdleStateHandler(ctx, connectContext.keepAliveSeconds());
        writeSuccessfulConnAck(ctx, connectContext, sessionPresent);
        // Messages resumed from the previous session count toward the new Receive Maximum (MQTT-4.9.0-1).
        inflightManager.restoreInflightState(
            connectContext.clientId(), sessionPresent, ctx.channel(), sessionStateManager.receiveMaximum(connectContext.clientId())
        );
        Instant connectedAt = Instant.now();
        registerConnectedSession(ctx.channel(), connectContext, authResult, connectedAt);
        if (sessionPresent) {
            publishRouter.drainQueuedMessages(connectContext.clientId(), ctx.channel());
        }
        publishConnectedLifecycleEvents(connectContext);
        adminReporter.upsertClientSession(
            connectContext.clientId(),
            nodeId,
            connectContext.clientIp(),
            connectContext.keepAliveSeconds(),
            connectContext.connectionType(),
            connectContext.username(),
            connectedAt.toEpochMilli()
        );
        scheduleClientSubscriptionsSync(connectContext.clientId());
        if (isTracingEnabled()) {
            traceEvent("INFO", "mqtt_connected", connectContext.clientId(), connectContext.clientIp(),
                connectContext.username(), "", 0, false, null,
                "protocol=" + (connectContext.mqtt5() ? "MQTT_5" : "MQTT_3_1_1")
                    + " cleanStart=" + connectContext.cleanStart()
                    + " keepAlive=" + connectContext.keepAliveSeconds()
                    + " sessionPresent=" + sessionPresent);
        }
        logAcceptedConnect(connectContext);
    }

    private void updateChannelIdleStateHandler(ChannelHandlerContext ctx, int keepAliveSeconds) {
        if (ctx.pipeline().get("idle-state") == null) {
            return;
        }
        int readerIdleSeconds = keepAliveSeconds <= 0 ? 0 : (int) Math.ceil(keepAliveSeconds * 1.5);
        ctx.pipeline().replace("idle-state", "idle-state", new IdleStateHandler(readerIdleSeconds, 0, 0));
    }

    private boolean hasPersistedSession(PendingConnectContext connectContext) {
        if (connectContext.cleanStart()) {
            return false;
        }
        String clientId = connectContext.clientId();
        return sessionStateManager.hasPersistentOfflineSession(clientId)
            || sessionStateManager.hasQueuedMessages(clientId)
            || inflightManager.hasPersistedSessionState(clientId, subscriptionRegistry);
    }

    private void prepareConnectedChannel(Channel channel, PendingConnectContext connectContext) {
        channel.attr(CLIENT_ID).set(connectContext.clientId());
        channel.attr(CLEAN_START).set(connectContext.cleanStart());
        channel.attr(GRACEFUL_DISCONNECT).set(false);
        if (connectContext.mqtt5()) {
            channel.attr(TOPIC_ALIAS_TABLE).set(new TopicAliasTable(DEFAULT_TOPIC_ALIAS_MAXIMUM));
        } else {
            channel.attr(TOPIC_ALIAS_TABLE).set(null);
        }
        applyWillMessageState(channel, connectContext);
    }

    private void applyWillMessageState(Channel channel, PendingConnectContext connectContext) {
        if (connectContext.willMessage() == null) {
            channel.attr(WILL_MESSAGE).set(null);
            willMessageStore.remove(connectContext.clientId());
            return;
        }
        if (willPersistenceEnabled) {
            channel.attr(WILL_MESSAGE).set(null);
            willMessageStore.save(connectContext.clientId(), connectContext.willMessage());
            return;
        }
        channel.attr(WILL_MESSAGE).set(connectContext.willMessage());
    }

    private void writeSuccessfulConnAck(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        boolean sessionPresent
    ) {
        if (connectContext.mqtt5()) {
            ctx.writeAndFlush(MqttMessageBuilders.connAck()
                .sessionPresent(sessionPresent)
                .returnCode(MqttConnectReturnCode.CONNECTION_ACCEPTED)
                .properties(buildConnAckProperties(connectContext))
                .build());
            return;
        }
        ctx.writeAndFlush(MqttMessageBuilders.connAck()
            .sessionPresent(sessionPresent)
            .returnCode(MqttConnectReturnCode.CONNECTION_ACCEPTED)
            .build());
    }

    private void registerConnectedSession(
        Channel channel,
        PendingConnectContext connectContext,
        AuthResult authResult,
        Instant connectedAt
    ) {
        sessionRegistry.register(new ClientSession(
            connectContext.clientId(),
            channel,
            connectContext.connectionType(),
            connectContext.cleanStart(),
            connectContext.sessionExpirySeconds(),
            connectContext.username(),
            connectContext.serviceNodeIp(),
            connectContext.keepAliveSeconds(),
            authResult.superuser(),
            connectedAt,
            connectContext.mqttVersion()
        ));
        applyGlobalClientOnlineAfterLocalConnect(connectContext.clientId(), connectedAt.toEpochMilli());
    }

    private void publishConnectedLifecycleEvents(PendingConnectContext connectContext) {
        eventPublisher.publishClientConnected(
            connectContext.clientId(),
            connectContext.clientIp(),
            connectContext.username(),
            connectContext.connectionType(),
            connectContext.serviceNodeIp(),
            connectContext.keepAliveSeconds(),
            (topic, payload, qos) -> publishInternal("system", topic, payload, qos, false)
        );
    }

    private void logAcceptedConnect(PendingConnectContext connectContext) {
        if (!LOG.isLoggable(Level.FINE)) {
            return;
        }
        LOG.fine("[CONNECT] accepted clientId=" + connectContext.clientId()
            + ", connectionType=" + connectContext.connectionType()
            + ", username=" + connectContext.username()
            + ", serviceNodeIp=" + connectContext.serviceNodeIp()
            + ", protocol=" + connectContext.mqttVersion()
            + ", cleanStart=" + connectContext.cleanStart()
            + ", sessionExpirySeconds=" + connectContext.sessionExpirySeconds()
            + ", keepAliveSeconds=" + connectContext.keepAliveSeconds());
    }

    private boolean handlePublishAclError(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        Throwable error,
        long aclDurationNanos
    ) {
        if (error == null) {
            return false;
        }
        securityPipelineMetrics.recordPublishAclError(
            aclDurationNanos,
            publishContext.clientId(),
            publishContext.topic(),
            error
        );
        LOG.log(Level.WARNING, "[ACL] async publish acl failed clientId=" + publishContext.clientId()
            + ", topic=" + publishContext.topic(), error);
        if (isTracingEnabled()) {
            traceEvent("WARN", "mqtt_publish_denied", publishContext.clientId(), resolveClientIp(ctx.channel()),
                sessionRegistry.get(publishContext.clientId()).map(ClientSession::username).orElse(""),
                publishContext.topic(), publishContext.qos(), publishContext.retain(), null,
                "reason=acl_error error=" + (error == null ? "" : error.getMessage()));
        }
        handleDeniedPublish(
            ctx,
            publishContext.clientId(),
            publishContext.topic(),
            publishContext.qos(),
            publishContext.packetId()
        );
        return true;
    }

    private boolean handlePublishAclDeny(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        AclDecision decision,
        long aclDurationNanos
    ) {
        if (decision == AclDecision.ALLOW) {
            return false;
        }
        securityPipelineMetrics.recordPublishAclDeny(
            aclDurationNanos,
            publishContext.clientId(),
            publishContext.topic()
        );
        if (isTracingEnabled()) {
            traceEvent("WARN", "mqtt_publish_denied", publishContext.clientId(), resolveClientIp(ctx.channel()),
                sessionRegistry.get(publishContext.clientId()).map(ClientSession::username).orElse(""),
                publishContext.topic(), publishContext.qos(), publishContext.retain(), null,
                "reason=acl_denied");
        }
        handleDeniedPublish(
            ctx,
            publishContext.clientId(),
            publishContext.topic(),
            publishContext.qos(),
            publishContext.packetId()
        );
        return true;
    }

    private void completeAuthorizedPublish(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        long aclDurationNanos
    ) {
        securityPipelineMetrics.recordPublishAclAllow(
            aclDurationNanos,
            publishContext.clientId(),
            publishContext.topic()
        );
        LogTraceManager tracer = this.logTraceManager;
        if (tracer != null) {
            tracer.emitLazy(
                "INFO",
                "mqtt_publish_received",
                publishContext.clientId(),
                () -> resolveClientIp(ctx.channel()),
                () -> sessionRegistry.get(publishContext.clientId()).map(ClientSession::username).orElse(""),
                publishContext.topic(),
                publishContext.effectiveQos(),
                publishContext.retain(),
                () -> publishContext.payload().toBytes(),
                () -> publishContext.packetId() >= 0 ? "packetId=" + publishContext.packetId() : ""
            );
        }
        if (publishContext.qos() == 2) {
            handleInboundQos2Publish(
                ctx,
                publishContext.clientId(),
                publishContext.topic(),
                publishContext.payload().toBytes(),
                publishContext.packetId(),
                publishContext.retain(),
                publishContext.expireAtMs(),
                publishContext.mqtt5Properties()
            );
            return;
        }
        processApplicationPublish(
            publishContext.clientId(),
            publishContext.topic(),
            publishContext.payload(),
            publishContext.effectiveQos(),
            publishContext.retain(),
            publishContext.expireAtMs(),
            publishContext.mqtt5Properties()
        );
        logAcceptedPublish(publishContext);
        if (publishContext.qos() == 1) {
            ctx.writeAndFlush(MqttMessageBuilders.pubAck().packetId(publishContext.packetId()).build());
        }
    }

    private void logAcceptedPublish(PublishContext publishContext) {
        LOG.fine(() -> "[PUBLISH] clientId=" + publishContext.clientId()
            + ", topic=" + publishContext.topic()
            + ", qos=" + publishContext.qos()
            + ", effectiveQos=" + publishContext.effectiveQos()
            + ", retain=" + publishContext.retain()
            + ", bytes=" + publishContext.payload().readableBytes());
    }

    private CompletableFuture<Void> executeOnEventLoopIfNeeded(ChannelHandlerContext ctx, Runnable task) {
        if (ctx.executor().inEventLoop()) {
            try {
                task.run();
                return CompletableFuture.completedFuture(null);
            } catch (Throwable throwable) {
                CompletableFuture<Void> failed = new CompletableFuture<>();
                failed.completeExceptionally(throwable);
                return failed;
            }
        }
        return executeOnEventLoop(ctx, task);
    }

    private CompletableFuture<Void> executeOnEventLoop(ChannelHandlerContext ctx, Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        try {
            ctx.executor().execute(() -> {
                try {
                    task.run();
                    future.complete(null);
                } catch (Throwable throwable) {
                    future.completeExceptionally(throwable);
                }
            });
        } catch (RejectedExecutionException exception) {
            future.completeExceptionally(exception);
        }
        return future;
    }

    private ChannelTaskSequencer publishSequencer(Channel channel) {
        ChannelTaskSequencer existing = channel.attr(PUBLISH_TASK_SEQUENCER).get();
        if (existing != null) {
            return existing;
        }
        ChannelTaskSequencer created = new ChannelTaskSequencer();
        ChannelTaskSequencer raced = channel.attr(PUBLISH_TASK_SEQUENCER).setIfAbsent(created);
        return raced == null ? created : raced;
    }

    private boolean shouldRejectWhileConnectPending(Channel channel, MqttMessageType messageType) {
        if (messageType == MqttMessageType.CONNECT) {
            return false;
        }
        return currentClientId(channel) == null
            && channel.hasAttr(CONNECT_IN_PROGRESS)
            && Boolean.TRUE.equals(channel.attr(CONNECT_IN_PROGRESS).get());
    }

    private static int normalizedWorkerCount(String category) {
        int processors = Runtime.getRuntime().availableProcessors();
        return Math.max(2, Math.min(16, processors));
    }

    private record PendingConnectContext(
        MqttVersion mqttVersion,
        boolean mqtt5,
        String clientId,
        boolean serverAssignedClientId,
        String username,
        String password,
        String clientIp,
        String connectionType,
        boolean cleanStart,
        long sessionExpirySeconds,
        int keepAliveSeconds,
        int receiveMaximum,
        int maxPacketSize,
        String serviceNodeIp,
        WillMessage willMessage,
        long authStartedAtNanos
    ) {
    }

    private record PublishContext(
        String clientId,
        String username,
        String topic,
        RoutablePayload payload,
        int qos,
        int effectiveQos,
        int packetId,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties,
        long aclStartedAtNanos
    ) {
    }

    private record PublishAclEvaluation(
        AclDecision decision,
        Throwable error
    ) {
    }

    private record PreparedPublish(
        ClientSession session,
        PublishContext context
    ) {
    }

    private static final class ChannelTaskSequencer {
        private final AtomicInteger pendingCount = new AtomicInteger(0);
        private CompletableFuture<Void> tail = CompletableFuture.completedFuture(null);

        boolean isIdle() {
            return pendingCount.get() == 0;
        }

        synchronized void submit(Supplier<CompletableFuture<Void>> taskSupplier) {
            pendingCount.incrementAndGet();
            tail = tail.handle((ignored, error) -> null)
                .thenCompose(ignored -> {
                    try {
                        CompletableFuture<Void> future = taskSupplier.get();
                        return future == null ? CompletableFuture.completedFuture(null) : future;
                    } catch (Throwable throwable) {
                        CompletableFuture<Void> failed = new CompletableFuture<>();
                        failed.completeExceptionally(throwable);
                        return failed;
                    }
                })
                .whenComplete((ignored, error) -> pendingCount.decrementAndGet())
                .exceptionally(error -> null);
        }
    }

    private boolean isPublishRateLimited(ChannelHandlerContext ctx, String clientId, int qos, int packetId, String topic) {
        long now = System.currentTimeMillis();
        String limitedType = rateLimiter.checkPublish(clientId, resolveClientIp(ctx.channel()), now);
        if (limitedType != null) {
            handleRateLimitedPublish(ctx, clientId, limitedType, qos, packetId, topic);
            return true;
        }
        return false;
    }

    private static int normalizeQos(int qos) {
        if (qos <= MqttQoS.AT_MOST_ONCE.value()) {
            return MqttQoS.AT_MOST_ONCE.value();
        }
        if (qos >= MqttQoS.EXACTLY_ONCE.value()) {
            return MqttQoS.EXACTLY_ONCE.value();
        }
        return qos;
    }

    private static int normalizeMaxQos(int qos) {
        return normalizeQos(qos);
    }

    private int capByMaxQos(int qos) {
        return Math.min(normalizeQos(qos), maxAllowedQos);
    }

    private void handleRateLimitedPublish(
            ChannelHandlerContext ctx,
            String clientId,
            String type,
            int qos,
            int packetId,
            String topic
    ) {
        LOG.warning(() -> "[RATE_LIMIT] publish throttled type=" + type
                + ", clientId=" + clientId + ", topic=" + topic + ", qos=" + qos);
        if (qos == 1) {
            ctx.writeAndFlush(MqttMessageBuilders.pubAck().packetId(packetId).build());
            return;
        }
        if (qos == 2) {
            ctx.writeAndFlush(MqttPacketFactory.buildPubRecMessage(packetId));
        }
    }

    private void cleanupRateLimitState() {
        rateLimiter.cleanupIfDue(System.currentTimeMillis());
    }

    private boolean isConnectRateLimited(ChannelHandlerContext ctx, boolean mqtt5) {
        String limitedType = rateLimiter.checkConnect(resolveClientIp(ctx.channel()), System.currentTimeMillis());
        if (limitedType != null) {
            handleRateLimitedConnect(ctx, limitedType, mqtt5);
            return true;
        }
        return false;
    }

    private void handleRateLimitedConnect(ChannelHandlerContext ctx, String type, boolean mqtt5) {
        LOG.warning(() -> "[RATE_LIMIT] connect throttled type=" + type + ", remote=" + ctx.channel().remoteAddress());
        rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_SERVER_UNAVAILABLE, mqtt5);
    }

    private String resolveServiceNodeIp(Channel channel) {
        return eventPublisher.resolveServiceNodeIp(channel);
    }

}
