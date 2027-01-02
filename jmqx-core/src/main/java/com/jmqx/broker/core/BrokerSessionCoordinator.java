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

import com.jmqx.admin.AdminReporter;
import com.jmqx.broker.protocol.MqttPacketFactory;
import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.common.SharedSubscription;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.SubscriptionOptions;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.router.global.GlobalSubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.session.SessionState;
import com.jmqx.session.SessionStateManager;
import com.jmqx.spi.BrokerHookRegistry;
import com.jmqx.spi.ClientDisconnectedEvent;
import com.jmqx.store.session.PersistentSessionStore;
import com.jmqx.store.will.WillMessageStore;
import com.jmqx.trace.LogTraceManager;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttReasonCodeAndPropertiesVariableHeader;
import io.netty.handler.codec.mqtt.MqttVersion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Coordinates session lifecycle locking, disconnect/takeover/expiry cleanup, persistent
 * session snapshots, global metadata route announcements, admin subscription sync, and
 * live log tracing helpers.
 */
final class BrokerSessionCoordinator {
    private static final int SESSION_LOCK_STRIPES = 64;
    private static final String SUBSCRIPTION_NAMESPACE = "route.subscription";
    private static final String SESSION_NAMESPACE = "session.client";
    private static final String OP_REGISTER = "register";
    private static final String OP_UNREGISTER = "unregister";
    private static final String OP_ONLINE = "online";
    private static final String OP_AUTH_CACHE_EVICT = "auth_cache_evict";
    private static final long ADMIN_SUBSCRIPTIONS_SYNC_DEBOUNCE_MS = 300L;

    private final SessionRegistry sessionRegistry;
    private final SubscriptionRegistry subscriptionRegistry;
    private final SharedSubscriptionManager sharedSubscriptionManager;
    private final SessionStateManager sessionStateManager;
    private final BrokerInflightManager inflightManager;
    private final ClientAuthenticator clientAuthenticator;
    private final WillMessageStore willMessageStore;
    private final boolean willPersistenceEnabled;
    private final GlobalSubscriptionRegistry globalSubscriptionRegistry;
    private final AsyncMetadataCommandSubmitter metadataCommandSubmitter;
    private final BrokerEventPublisher eventPublisher;
    private final AdminReporter adminReporter;
    private final ScheduledExecutorService maintenanceExecutor;
    private final String nodeId;
    private final AtomicBoolean closed;
    private final MqttProtocolSupport.InternalPublishCallback internalPublish;
    private final BrokerHookRegistry hookRegistry;
    private final Logger log;

    // Striped per-client locks serialize teardown (onDisconnect, session expiry) against takeover setup.
    private final Object[] sessionLifecycleLocks = newSessionLifecycleLocks();
    private final ConcurrentMap<String, Long> adminSubscriptionsSyncDeadlineByClient = new ConcurrentHashMap<>();

    private volatile PersistentSessionStore persistentSessionStore = PersistentSessionStore.NOOP;
    /**
     * Session expiry applied to MQTT 3.1.1 persistent sessions, which cannot state one themselves.
     * Defaults to 7 days (604800s); 0 restores never-expire semantics.
     */
    private volatile long persistentSessionExpirySeconds = 604800L;
    private volatile LogTraceManager logTraceManager;

    BrokerSessionCoordinator(
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        SharedSubscriptionManager sharedSubscriptionManager,
        SessionStateManager sessionStateManager,
        BrokerInflightManager inflightManager,
        ClientAuthenticator clientAuthenticator,
        WillMessageStore willMessageStore,
        GlobalSubscriptionRegistry globalSubscriptionRegistry,
        AsyncMetadataCommandSubmitter metadataCommandSubmitter,
        BrokerEventPublisher eventPublisher,
        AdminReporter adminReporter,
        ScheduledExecutorService maintenanceExecutor,
        String nodeId,
        AtomicBoolean closed,
        MqttProtocolSupport.InternalPublishCallback internalPublish,
        BrokerHookRegistry hookRegistry,
        Logger log
    ) {
        this.sessionRegistry = sessionRegistry;
        this.subscriptionRegistry = subscriptionRegistry;
        this.sharedSubscriptionManager = sharedSubscriptionManager;
        this.sessionStateManager = sessionStateManager;
        this.inflightManager = inflightManager;
        this.clientAuthenticator = clientAuthenticator;
        this.willMessageStore = willMessageStore;
        this.willPersistenceEnabled = willMessageStore != WillMessageStore.NOOP;
        this.globalSubscriptionRegistry = globalSubscriptionRegistry;
        this.metadataCommandSubmitter = metadataCommandSubmitter;
        this.eventPublisher = eventPublisher;
        this.adminReporter = adminReporter;
        this.maintenanceExecutor = maintenanceExecutor;
        this.nodeId = nodeId;
        this.closed = closed;
        this.internalPublish = internalPublish;
        this.hookRegistry = hookRegistry == null ? BrokerHookRegistry.empty() : hookRegistry;
        this.log = log;
    }

    void setPersistentSessionStore(PersistentSessionStore store) {
        this.persistentSessionStore = store == null ? PersistentSessionStore.NOOP : store;
    }

    PersistentSessionStore persistentSessionStore() {
        return persistentSessionStore;
    }

    void setPersistentSessionExpirySeconds(long seconds) {
        this.persistentSessionExpirySeconds = Math.max(0L, seconds);
    }

    /** Returns {@link Long#MAX_VALUE} when configured seconds is {@code <= 0} (never expire). */
    long persistentSessionExpiry() {
        long configured = this.persistentSessionExpirySeconds;
        return configured <= 0L ? Long.MAX_VALUE : configured;
    }

    void setLogTraceManager(LogTraceManager logTraceManager) {
        this.logTraceManager = logTraceManager;
    }

    LogTraceManager logTraceManager() {
        return logTraceManager;
    }

    boolean isTracingEnabled() {
        LogTraceManager tracer = this.logTraceManager;
        return tracer != null && tracer.hasActiveTraces();
    }

    void traceEvent(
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

    void withSessionLock(String clientId, Runnable action) {
        synchronized (sessionLifecycleLock(clientId)) {
            action.run();
        }
    }

    void onDisconnect(Channel channel) {
        String clientId = channel.attr(MqttProtocolSupport.CLIENT_ID).get();
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        // Run cleanup exactly once per channel even when exceptionCaught and channelInactive both fire.
        AtomicBoolean candidate = new AtomicBoolean(false);
        AtomicBoolean existing = channel.attr(MqttProtocolSupport.DISCONNECT_HANDLED).setIfAbsent(candidate);
        AtomicBoolean handled = existing == null ? candidate : existing;
        if (!handled.compareAndSet(false, true) || closed.get()) {
            return;
        }
        withSessionLock(clientId, () -> disconnectSession(channel, clientId));
    }

    void handleDisconnectPacket(ChannelHandlerContext ctx, MqttMessage message) {
        boolean graceful = true;
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        if (message.variableHeader() instanceof MqttReasonCodeAndPropertiesVariableHeader header) {
            if (header.reasonCode() == MqttProtocolSupport.DISCONNECT_WITH_WILL_REASON_CODE) {
                graceful = false;
            }
            if (clientId != null && MqttProtocolSupport.hasAnyProperty(header.properties())) {
                MqttProperties.MqttProperty<?> expiryProp = header.properties().getProperty(
                    MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value()
                );
                if (expiryProp != null && expiryProp.value() instanceof Integer seconds) {
                    sessionStateManager.updateSessionExpiry(clientId, Math.max(0L, Integer.toUnsignedLong(seconds)));
                }
            }
        }
        ctx.channel().attr(MqttProtocolSupport.GRACEFUL_DISCONNECT).set(graceful);
        final boolean isGraceful = graceful;
        log.fine(() -> "[DISCONNECT] clientId=" + clientId + ", graceful=" + isGraceful);
        ctx.close();
    }

    /**
     * MQTT-3.1.4-2/3: displaces an existing session sharing the same client id, sending reason 0x8E
     * to MQTT 5 clients and tearing down the old session before the new one takes ownership.
     */
    void supersedePreviousSession(String clientId) {
        ClientSession previous = sessionRegistry.get(clientId).orElse(null);
        if (previous == null) {
            return;
        }
        Channel previousChannel = previous.channel();
        boolean connected = previousChannel != null && previousChannel.isActive();
        if (connected && previous.protocolVersion() == MqttVersion.MQTT_5) {
            previousChannel.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(MqttProtocolSupport.SESSION_TAKEN_OVER));
        }
        // Prevent the displaced channel's subsequent channelInactive from running cleanup a second time.
        if (previousChannel != null) {
            previousChannel.attr(MqttProtocolSupport.DISCONNECT_HANDLED).setIfAbsent(new AtomicBoolean(true));
        }
        disconnectSession(previousChannel, clientId);
        if (connected) {
            previousChannel.close();
        }
    }

    void disconnectSession(Channel channel, String clientId) {
        ClientSession session = sessionRegistry.get(clientId).orElse(null);
        if (session != null && (session.channel() != channel || !sessionRegistry.remove(clientId, channel))) {
            log.fine(() -> "[SESSION] ignoring stale channel disconnect clientId=" + clientId);
            return;
        }
        String username = session == null ? null : session.username();
        String connectionType = session == null ? null : session.connectionType();
        String serviceNodeIp = session == null ? null : session.serviceNodeIp();
        int keepAliveSeconds = session == null ? 0 : session.keepAliveSeconds();
        String clientIp = resolveClientIp(channel);
        boolean cleanStart = Optional.ofNullable(channel.attr(MqttProtocolSupport.CLEAN_START).get()).orElse(false);
        long sessionExpirySeconds = session == null
            ? MqttProtocolSupport.SESSION_EXPIRY_IMMEDIATE
            : session.sessionExpiryIntervalSeconds();
        boolean gracefulDisconnect = Optional.ofNullable(channel.attr(MqttProtocolSupport.GRACEFUL_DISCONNECT).get()).orElse(false);
        WillMessage willToPublish = gracefulDisconnect ? null : resolveWillMessage(channel, clientId);
        channel.attr(MqttProtocolSupport.WILL_MESSAGE).set(null);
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
                internalPublish.publish(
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
                log.fine(() -> "[WILL] published clientId=" + clientId + ", topic=" + willToPublish.topic());
            }
            willMessageStore.remove(clientId);
        };
        Runnable onSessionExpire = () -> withSessionLock(clientId, () -> {
            if (sessionRegistry.get(clientId).isPresent()) {
                return;
            }
            expireSessionState(clientId, cleanStart, sessionExpirySeconds);
        });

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
            (topic, payload, qos) -> internalPublish.publish("system", topic, payload, qos, false)
        );
        if (!hookRegistry.isEmpty()) {
            hookRegistry.fireClientDisconnected(new ClientDisconnectedEvent(
                clientId,
                username,
                clientIp,
                connectionType,
                gracefulDisconnect,
                cleanStart,
                System.currentTimeMillis()
            ));
        }
        if (isTracingEnabled()) {
            traceEvent("INFO", "mqtt_disconnected", clientId, clientIp, username, "", 0, false, null,
                "graceful=" + gracefulDisconnect + " cleanStart=" + cleanStart + " hasWill=" + hasWill);
        }
        log.fine(() -> "[SESSION] offline clientId=" + clientId
            + ", cleanStart=" + cleanStart + ", sessionExpirySeconds=" + sessionExpirySeconds
            + ", retainedOffline=" + retainedOffline);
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

    private static boolean shouldClearSessionState(boolean cleanStart, long sessionExpirySeconds) {
        return cleanStart || sessionExpirySeconds == MqttProtocolSupport.SESSION_EXPIRY_IMMEDIATE;
    }

    void persistSessionSnapshot(String clientId, long sessionExpirySeconds, long expireAtMs) {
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

    void restorePersistedSubscriptions(String clientId, PersistentSessionStore.PersistedSession persisted) {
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

    boolean hasPersistedSession(String clientId, boolean cleanStart) {
        if (cleanStart) {
            return false;
        }
        return sessionStateManager.hasPersistentOfflineSession(clientId)
            || sessionStateManager.hasQueuedMessages(clientId)
            || inflightManager.hasPersistedSessionState(clientId, subscriptionRegistry);
    }

    void applyWillMessageState(Channel channel, String clientId, WillMessage willMessage) {
        if (willMessage == null) {
            channel.attr(MqttProtocolSupport.WILL_MESSAGE).set(null);
            willMessageStore.remove(clientId);
            return;
        }
        if (willPersistenceEnabled) {
            channel.attr(MqttProtocolSupport.WILL_MESSAGE).set(null);
            willMessageStore.save(clientId, willMessage);
            return;
        }
        channel.attr(MqttProtocolSupport.WILL_MESSAGE).set(willMessage);
    }

    WillMessage resolveWillMessage(Channel channel, String clientId) {
        WillMessage willMessage = channel.attr(MqttProtocolSupport.WILL_MESSAGE).get();
        if (willMessage == null && clientId != null && !clientId.isBlank()) {
            willMessage = willMessageStore.get(clientId).orElse(null);
        }
        return willMessage;
    }

    /** MQTT 5 learns the reason (0x82) before the connection is closed; MQTT 3.1.1 is just closed. */
    void rejectProtocolError(ChannelHandlerContext ctx, String clientId) {
        if (clientId != null && isMqtt5Session(clientId)) {
            ctx.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(MqttProtocolSupport.PROTOCOL_ERROR))
                .addListener(future -> ctx.close());
            return;
        }
        ctx.close();
    }

    boolean isMqtt5Session(String clientId) {
        return sessionRegistry.get(clientId)
            .map(session -> session.protocolVersion() == MqttVersion.MQTT_5)
            .orElse(false);
    }

    /** Debounces admin subscription synchronization to avoid sending a full snapshot after every SUB/UNSUB. */
    void scheduleClientSubscriptionsSync(String clientId) {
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
            // Broker is shutting down; skip trailing admin sync.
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

    private void syncClientSubscriptionsForAdmin(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        try {
            List<String> topics = new ArrayList<>(subscriptionRegistry.findSubscriptions(clientId).keySet());
            adminReporter.upsertClientSubscriptions(clientId, topics);
        } catch (Exception exception) {
            log.warning("[ADMIN] sync subscriptions failed, clientId=" + clientId + ", error=" + exception.getMessage());
        }
    }

    void reregisterGlobalRoutes() {
        if (closed.get()) {
            return;
        }
        Set<String> topicFilters = subscriptionRegistry.topicFilters();
        for (String topicFilter : topicFilters) {
            applyGlobalRegisterAfterLocal(topicFilter);
        }
        if (!topicFilters.isEmpty()) {
            int count = topicFilters.size();
            log.info(() -> "[CLUSTER] re-announced " + count + " local topic filter(s) after metadata reset");
        }
    }

    void applyGlobalRegisterAfterLocal(String topicFilter) {
        if (globalSubscriptionRegistry == null || topicFilter == null || topicFilter.isBlank()) {
            return;
        }
        SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
        String normalized = SharedSubscription.normalizeTopicFilter(topicFilter);
        String group = shared == null ? null : shared.group();
        metadataCommandSubmitter.submitAsync(
            new MetadataCommand(SUBSCRIPTION_NAMESPACE, OP_REGISTER, normalized, group, nodeId),
            "global-register topicFilter=" + topicFilter
        );
    }

    void applyGlobalUnregisterAfterLocal(String topicFilter) {
        if (globalSubscriptionRegistry == null || topicFilter == null || topicFilter.isBlank()) {
            return;
        }
        SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
        String normalized = SharedSubscription.normalizeTopicFilter(topicFilter);
        String group = shared == null ? null : shared.group();
        metadataCommandSubmitter.submitAsync(
            new MetadataCommand(SUBSCRIPTION_NAMESPACE, OP_UNREGISTER, normalized, group, nodeId),
            "global-unregister topicFilter=" + topicFilter
        );
    }

    void applyGlobalClientOnlineAfterLocalConnect(String clientId, long connectedAtMs) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        metadataCommandSubmitter.submitAsync(
            new MetadataCommand(SESSION_NAMESPACE, OP_ONLINE, clientId, String.valueOf(Math.max(0L, connectedAtMs)), nodeId),
            "session-online clientId=" + clientId
        );
    }

    void applyGlobalClientAuthCacheEvictAfterDisconnect(String clientId, String username) {
        if ((clientId == null || clientId.isBlank()) && (username == null || username.isBlank())) {
            return;
        }
        metadataCommandSubmitter.submitAsync(
            new MetadataCommand(
                SESSION_NAMESPACE,
                OP_AUTH_CACHE_EVICT,
                clientId == null ? "" : clientId,
                username == null ? "" : username,
                nodeId
            ),
            "auth-cache-evict clientId=" + clientId
        );
    }

    String resolveClientIp(Channel channel) {
        return eventPublisher.resolveClientIp(channel);
    }

    String resolveServiceNodeIp(Channel channel) {
        return eventPublisher.resolveServiceNodeIp(channel);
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
}
