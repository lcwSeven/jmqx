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

import com.jmqx.broker.protocol.MqttPacketFactory;
import com.jmqx.broker.protocol.MqttPublishFrameEncoder;
import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.SubscriptionOptions;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.router.global.GlobalSubscriptionMatch;
import com.jmqx.router.global.GlobalSubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.QueuedPublish;
import com.jmqx.session.SessionRegistry;
import com.jmqx.session.SessionStateManager;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.trace.LogTraceManager;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.handler.codec.mqtt.MqttEncoder;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import io.netty.util.ReferenceCountUtil;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.logging.Logger;

/**
 * Owns publish routing, short-TTL global route caching, two-level shared-subscription
 * selection, MQTT 5.0 subscription options / property forwarding, Receive Maximum / offline
 * MQueue backpressure, zero-copy local delivery (QoS 0 pre-encoded fan-out), and cluster dispatch.
 */
public final class PublishRouter {
    private static final long GLOBAL_MATCH_CACHE_TTL_MS = 200L;
    private static final int GLOBAL_MATCH_CACHE_MAX_TOPICS = 16_384;
    private static final GlobalSubscriptionMatch EMPTY_GLOBAL_MATCH =
        new GlobalSubscriptionMatch(Collections.emptySet(), Collections.emptyMap());

    private final SessionRegistry sessionRegistry;
    private final SubscriptionRegistry subscriptionRegistry;
    private final GlobalSubscriptionRegistry globalSubscriptionRegistry;
    private final SharedSubscriptionManager sharedSubscriptionManager;
    private final BrokerInflightManager inflightManager;
    private final ClusterMessageDispatcher clusterMessageDispatcher;
    private final String nodeId;
    private final int maxAllowedQos;
    private final boolean publishNoLocalEnabled;
    private final SessionStateManager sessionStateManager;
    private final Logger logger;
    /** QoS 0 messages dropped because the subscriber's socket buffer was above the high watermark. */
    private final LongAdder qos0DroppedNotWritable = new LongAdder();
    private final AtomicLong lastNotWritableLogCount = new AtomicLong();
    private volatile LogTraceManager logTraceManager;

    private final ConcurrentMap<String, AtomicLong> sharedGroupNodeRoundRobin = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, SharedGroupNodeOrderSnapshot> sharedGroupNodeOrderSnapshots = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CachedGlobalMatch> globalMatchCache = new ConcurrentHashMap<>();
    private final ThreadLocal<RouteScratch> routeScratchHolder = ThreadLocal.withInitial(RouteScratch::new);
    private final ThreadLocal<DeliveryScratch> deliveryScratchHolder = ThreadLocal.withInitial(DeliveryScratch::new);

    public PublishRouter(
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        GlobalSubscriptionRegistry globalSubscriptionRegistry,
        SharedSubscriptionManager sharedSubscriptionManager,
        BrokerInflightManager inflightManager,
        ClusterMessageDispatcher clusterMessageDispatcher,
        String nodeId,
        int maxAllowedQos,
        boolean publishNoLocalEnabled,
        Logger logger
    ) {
        this(
            sessionRegistry,
            subscriptionRegistry,
            globalSubscriptionRegistry,
            sharedSubscriptionManager,
            inflightManager,
            clusterMessageDispatcher,
            nodeId,
            maxAllowedQos,
            publishNoLocalEnabled,
            null,
            logger
        );
    }

    public PublishRouter(
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        GlobalSubscriptionRegistry globalSubscriptionRegistry,
        SharedSubscriptionManager sharedSubscriptionManager,
        BrokerInflightManager inflightManager,
        ClusterMessageDispatcher clusterMessageDispatcher,
        String nodeId,
        int maxAllowedQos,
        boolean publishNoLocalEnabled,
        SessionStateManager sessionStateManager,
        Logger logger
    ) {
        this.sessionRegistry = sessionRegistry;
        this.subscriptionRegistry = subscriptionRegistry;
        this.globalSubscriptionRegistry = globalSubscriptionRegistry;
        this.sharedSubscriptionManager = sharedSubscriptionManager;
        this.inflightManager = inflightManager;
        this.clusterMessageDispatcher = clusterMessageDispatcher;
        this.nodeId = nodeId;
        this.maxAllowedQos = maxAllowedQos;
        this.publishNoLocalEnabled = publishNoLocalEnabled;
        this.sessionStateManager = sessionStateManager;
        this.logger = logger == null ? Logger.getLogger(PublishRouter.class.getName()) : logger;
    }

    public void setLogTraceManager(LogTraceManager logTraceManager) {
        this.logTraceManager = logTraceManager;
    }

    /**
     * Fast check indicating whether any local subscriber, remote normal node, or shared group matches {@code topic}.
     */
    public boolean hasAnySubscriber(String topic) {
        if (topic == null || topic.isBlank()) {
            return false;
        }
        if (subscriptionRegistry.hasMatch(topic)) {
            return true;
        }
        GlobalSubscriptionMatch globalMatch = resolveGlobalMatch(topic);
        if (!globalMatch.sharedGroupToNodes().isEmpty()) {
            return true;
        }
        for (String targetNodeId : globalMatch.normalNodes()) {
            if (targetNodeId != null && !targetNodeId.isBlank() && !targetNodeId.equals(nodeId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Routes one message to matching local subscribers and remote cluster nodes.
     */
    public void routeMessage(String sourceClientId, String topic, RoutablePayload payload, int publishQos) {
        routeMessage(sourceClientId, topic, payload, publishQos, false, 0L, MqttProperties.NO_PROPERTIES);
    }

    /**
     * Routes one message with MQTT 5.0 retain flag, expiry timestamp, and forwardable properties.
     */
    public void routeMessage(
        String sourceClientId,
        String topic,
        RoutablePayload payload,
        int publishQos,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        GlobalSubscriptionMatch globalMatch = resolveGlobalMatch(topic);
        RouteScratch routeScratch = prepareRouteScratch();
        Set<String> localSubscribers = routeScratch.localSubscribers();
        Map<String, Set<String>> localSharedSubscribers = routeScratch.localSharedSubscribers();
        Map<String, ClusterMessageDispatcher.DispatchTarget> remoteTargetPlans = routeScratch.remoteTargetPlans();
        try {
            subscriptionRegistry.collectSubscriptionMatch(topic, localSubscribers, localSharedSubscribers);
            buildRemoteNormalTargetPlans(globalMatch, remoteTargetPlans);
            selectSharedDeliveryTargets(localSharedSubscribers, globalMatch, localSubscribers, remoteTargetPlans);
            deliverToLocalSubscribers(
                sourceClientId, topic, payload, localSubscribers, publishQos, retain, expireAtMs, mqtt5Properties
            );
            if (!remoteTargetPlans.isEmpty()) {
                clusterMessageDispatcher.dispatch(topic, payload.toBytes(), publishQos, remoteTargetPlans);
                logger.fine(() -> "[ROUTE][CLUSTER] topic=" + topic + ", remoteTargets=" + remoteTargetPlans.keySet());
            }
        } finally {
            routeScratch.clear();
        }
    }

    /**
     * Drains queued offline or Receive-Maximum-backpressured messages for {@code clientId}.
     *
     * <p>The persisted queue copy of a message is removed only once the message is known to survive a crash:
     * after it has been sent for QoS 0, after the synchronous QoS 2 inflight save, and for QoS 1 (whose
     * inflight save is asynchronous) after that save has been executed. Deleting it up front opened a window
     * in which a crash lost the message from both the queue and the inflight store.</p>
     */
    public void drainQueuedMessages(String clientId, Channel channel) {
        if (sessionStateManager == null || clientId == null || clientId.isBlank()
            || channel == null || !channel.isActive()) {
            return;
        }
        ClientSession session = sessionRegistry.get(clientId).orElse(null);
        boolean mqtt5 = session != null && session.protocolVersion() == MqttVersion.MQTT_5;
        int receiveMax = sessionStateManager.receiveMaximum(clientId);
        int maxPacketSize = sessionStateManager.maxPacketSize(clientId);
        boolean flushedAny = false;
        while (channel.isActive()) {
            // Stop before refilling a buffer that is already above the high watermark; the rest is
            // drained by the writability-changed notification.
            if (!channel.isWritable()) {
                break;
            }
            if (!inflightManager.canSendOutbound(clientId, receiveMax)) {
                break;
            }
            QueuedPublish queued = sessionStateManager.pollQueuedDeferred(clientId);
            if (queued == null) {
                break;
            }
            long storageSeq = queued.storageSeq();
            byte[] payloadBytes = queued.payload() == null ? new byte[0] : queued.payload();
            if (exceedsMaxPacketSize(maxPacketSize, queued.topic(), payloadBytes.length)) {
                sessionStateManager.deleteQueued(clientId, storageSeq);
                continue;
            }
            MqttProperties outProps = mqtt5
                ? buildOutboundProperties(queued.properties(), queued.subscriptionId(), queued.expireAtMs())
                : MqttProperties.NO_PROPERTIES;
            if (outProps == null) {
                sessionStateManager.deleteQueued(clientId, storageSeq);
                continue;
            }
            int qos = resolveOutboundQos(queued.qos());
            if (qos == MqttQoS.AT_MOST_ONCE.value()) {
                channel.write(MqttPacketFactory.buildQos0PublishMessage(
                    queued.topic(), Unpooled.wrappedBuffer(payloadBytes), queued.retain(), outProps
                ));
                sessionStateManager.deleteQueued(clientId, storageSeq);
                flushedAny = true;
                continue;
            }
            int packetId = inflightManager.nextOutboundPacketId(clientId);
            if (qos == MqttQoS.AT_LEAST_ONCE.value()) {
                inflightManager.trackInflightQos1(clientId, packetId, queued.topic(), payloadBytes);
                channel.write(MqttPacketFactory.buildQos1PublishMessage(
                    queued.topic(), Unpooled.wrappedBuffer(payloadBytes), packetId, false, queued.retain(), outProps
                ));
                // Queued on the client's storage strip, behind the inflight save submitted just now.
                inflightManager.runAfterQos1Persist(clientId, () -> sessionStateManager.deleteQueued(clientId, storageSeq));
                flushedAny = true;
                continue;
            }
            inflightManager.trackInflightQos2(clientId, packetId, queued.topic(), payloadBytes);
            channel.write(MqttPacketFactory.buildQos2PublishMessage(
                queued.topic(), Unpooled.wrappedBuffer(payloadBytes), packetId, false, queued.retain(), outProps
            ));
            inflightManager.runAfterQos2Persist(clientId, () -> sessionStateManager.deleteQueued(clientId, storageSeq));
            flushedAny = true;
        }
        if (flushedAny && channel.isActive()) {
            channel.flush();
        }
    }

    /**
     * Sends one retained message to a single subscriber as part of a new subscription. Goes through the
     * normal delivery path so the granted QoS, Receive Maximum, Maximum Packet Size and the state of the
     * socket buffer all apply; the RETAIN flag stays set as required for a retained replay.
     */
    public void replayRetained(String clientId, RetainedMessage retained) {
        if (clientId == null || clientId.isBlank() || retained == null) {
            return;
        }
        if (retained.isExpired(System.currentTimeMillis())) {
            return;
        }
        byte[] payload = retained.payload() == null ? new byte[0] : retained.payload();
        RoutablePayload routable = RoutablePayload.fromBytes(payload);
        try {
            deliverToLocalSubscribers(
                null,
                retained.topic(),
                routable,
                Collections.singleton(clientId),
                retained.qos(),
                true,
                retained.expireAtMs(),
                MqttProperties.NO_PROPERTIES,
                true
            );
        } finally {
            routable.release();
        }
    }

    /**
     * Cluster entrypoint for messages already dispatched by another node (local fan-out only).
     */
    public void onClusterPublish(
        String topic,
        byte[] payload,
        int publishQos,
        boolean includeNormal,
        Set<String> sharedGroups
    ) {
        if (topic == null || topic.isBlank() || payload == null) {
            return;
        }
        int normalizedQos = resolveOutboundQos(publishQos);
        if (!includeNormal && (sharedGroups == null || sharedGroups.isEmpty())) {
            return;
        }
        RoutablePayload routablePayload = RoutablePayload.fromBytes(payload);
        RouteScratch routeScratch = prepareRouteScratch();
        Set<String> matchedDirect = routeScratch.localSubscribers();
        Map<String, Set<String>> matchedShared = routeScratch.localSharedSubscribers();
        try {
            subscriptionRegistry.collectSubscriptionMatch(topic, matchedDirect, matchedShared);
            Set<String> targets;
            if (includeNormal) {
                targets = matchedDirect;
            } else {
                matchedDirect.clear();
                targets = matchedDirect;
            }
            if (!matchedShared.isEmpty()) {
                matchedShared.forEach((group, candidates) -> {
                    if (sharedGroups != null && !sharedGroups.contains(group)) {
                        return;
                    }
                    String selected = sharedSubscriptionManager.selectSubscriber(group, candidates, sessionRegistry);
                    if (selected != null) {
                        targets.add(selected);
                    }
                });
            }
            if (!targets.isEmpty()) {
                deliverToLocalSubscribers(null, topic, routablePayload, targets, normalizedQos, false, 0L, MqttProperties.NO_PROPERTIES);
            }
        } finally {
            routeScratch.clear();
            routablePayload.release();
        }
    }

    private GlobalSubscriptionMatch resolveGlobalMatch(String topic) {
        if (topic == null || topic.isBlank() || globalSubscriptionRegistry == null) {
            return EMPTY_GLOBAL_MATCH;
        }
        long now = System.currentTimeMillis();
        long currentLogIndex = globalSubscriptionRegistry.appliedLogIndex();
        CachedGlobalMatch cached = globalMatchCache.get(topic);
        if (cached != null && cached.matches(currentLogIndex, now)) {
            return cached.match();
        }
        GlobalSubscriptionMatch fresh = globalSubscriptionRegistry.match(topic);
        if (fresh == null) {
            fresh = EMPTY_GLOBAL_MATCH;
        }
        if (cached == null && globalMatchCache.size() >= GLOBAL_MATCH_CACHE_MAX_TOPICS) {
            globalMatchCache.clear();
        }
        globalMatchCache.put(topic, new CachedGlobalMatch(fresh, currentLogIndex, now + GLOBAL_MATCH_CACHE_TTL_MS));
        return fresh;
    }

    private void buildRemoteNormalTargetPlans(
        GlobalSubscriptionMatch globalMatch,
        Map<String, ClusterMessageDispatcher.DispatchTarget> plans
    ) {
        if (globalMatch == null || globalMatch.normalNodes().isEmpty()) {
            return;
        }
        for (String targetNodeId : globalMatch.normalNodes()) {
            if (targetNodeId == null || targetNodeId.isBlank() || targetNodeId.equals(nodeId)) {
                continue;
            }
            plans.put(targetNodeId, ClusterMessageDispatcher.DispatchTarget.normalOnly());
        }
    }

    private void deliverToLocalSubscribers(
        String sourceClientId,
        String topic,
        RoutablePayload payload,
        Set<String> subscribers,
        int publishQos,
        boolean publishRetain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        deliverToLocalSubscribers(sourceClientId, topic, payload, subscribers, publishQos, publishRetain, expireAtMs,
            mqtt5Properties, false);
    }

    /**
     * @param retainedReplay true for a retained message sent because of a subscription: its RETAIN flag is
     *                       set whatever Retain As Published says (MQTT-3.3.1-9)
     */
    private void deliverToLocalSubscribers(
        String sourceClientId,
        String topic,
        RoutablePayload payload,
        Set<String> subscribers,
        int publishQos,
        boolean publishRetain,
        long expireAtMs,
        MqttProperties mqtt5Properties,
        boolean retainedReplay
    ) {
        if (subscribers.isEmpty()) {
            return;
        }
        logger.fine(() -> "[ROUTE][LOCAL] topic=" + topic + ", subscribers=" + subscribers.size());
        int outboundQos = resolveOutboundQos(publishQos);
        boolean hasPublishProps = hasAnyProperty(mqtt5Properties);
        DeliveryScratch deliveryScratch = deliveryScratchHolder.get();
        Set<Channel> channelsToFlush = deliveryScratch.channelsToFlush();
        channelsToFlush.clear();

        ByteBuf preEncodedV311 = null;
        ByteBuf preEncodedV5 = null;
        boolean rawEncodingFailed = false;
        try {
            for (String subscriber : subscribers) {
                if (shouldSkipLoopbackDelivery(sourceClientId, subscriber)) {
                    continue;
                }
                SubscriptionOptions subOptions = subscriptionRegistry.findMatchingSubscriptionOptions(subscriber, topic);
                // MQTT-3.8.3-2: No Local is an MQTT 5 per-subscription option and is always honored for that
                // subscription; without it (and on MQTT 3.1.1) a client receives its own publications.
                if (subOptions != null && subOptions.noLocal() && sourceClientId != null && sourceClientId.equals(subscriber)) {
                    continue;
                }
                int effectiveQos = subOptions == null ? outboundQos : Math.min(outboundQos, subOptions.qos());
                boolean outRetain = retainedReplay
                    || (subOptions != null && subOptions.retainAsPublished() && publishRetain);
                int subscriptionId = subOptions == null ? 0 : subOptions.subscriptionId();

                ClientSession session = resolveActiveSubscriberSession(subscriber);
                if (session == null) {
                    if (sessionStateManager != null && sessionStateManager.hasPersistentOfflineSession(subscriber)) {
                        sessionStateManager.enqueue(subscriber, new QueuedPublish(
                            topic, payload.toBytes().clone(), effectiveQos, outRetain, expireAtMs, mqtt5Properties, subscriptionId
                        ));
                    }
                    continue;
                }

                if (sessionStateManager != null) {
                    int maxPacketSize = sessionStateManager.maxPacketSize(subscriber);
                    if (exceedsMaxPacketSize(maxPacketSize, topic, payload.readableBytes())) {
                        continue;
                    }
                    if (effectiveQos > 0 && !inflightManager.canSendOutbound(subscriber, sessionStateManager.receiveMaximum(subscriber))) {
                        sessionStateManager.enqueue(subscriber, new QueuedPublish(
                            topic, payload.toBytes().clone(), effectiveQos, outRetain, expireAtMs, mqtt5Properties, subscriptionId
                        ));
                        continue;
                    }
                }

                Channel channel = session.channel();
                if (!channel.isWritable() && sessionStateManager != null) {
                    // Slow consumer: the socket buffer is above the high watermark. QoS 0 is expendable;
                    // QoS 1/2 wait in the session queue (drained when the buffer is writable again) rather
                    // than inflating the buffer further.
                    if (effectiveQos == MqttQoS.AT_MOST_ONCE.value()) {
                        recordQos0DroppedNotWritable(subscriber);
                    } else {
                        sessionStateManager.enqueue(subscriber, new QueuedPublish(
                            topic, payload.toBytes().clone(), effectiveQos, outRetain, expireAtMs, mqtt5Properties, subscriptionId
                        ));
                    }
                    continue;
                }
                boolean isMqtt5 = session.protocolVersion() == MqttVersion.MQTT_5;
                boolean canUseFastRawFrame = effectiveQos == MqttQoS.AT_MOST_ONCE.value()
                    && !outRetain
                    && subscriptionId == 0
                    && !hasPublishProps
                    && expireAtMs == 0L
                    && !rawEncodingFailed
                    && supportsRawFrameWrite(channel);

                if (canUseFastRawFrame) {
                    try {
                        if (isMqtt5) {
                            if (preEncodedV5 == null) {
                                preEncodedV5 = MqttPublishFrameEncoder.encodeQos0Publish(
                                    channel.alloc(), topic, payload.buffer(), false, true
                                );
                            }
                            channel.write(preEncodedV5.retainedDuplicate());
                        } else {
                            if (preEncodedV311 == null) {
                                preEncodedV311 = MqttPublishFrameEncoder.encodeQos0Publish(
                                    channel.alloc(), topic, payload.buffer(), false, false
                                );
                            }
                            channel.write(preEncodedV311.retainedDuplicate());
                        }
                        channelsToFlush.add(channel);
                        emitDeliveryTrace(sourceClientId, session, topic, effectiveQos, outRetain, payload);
                        continue;
                    } catch (IllegalArgumentException ignored) {
                        rawEncodingFailed = true;
                    }
                }

                MqttProperties outProps = isMqtt5
                    ? buildOutboundProperties(mqtt5Properties, subscriptionId, expireAtMs)
                    : MqttProperties.NO_PROPERTIES;
                if (outProps == null) {
                    // Message expired before delivery
                    continue;
                }

                if (effectiveQos == MqttQoS.AT_MOST_ONCE.value()) {
                    channel.write(MqttPacketFactory.buildQos0PublishMessage(topic, payload.retainedSlice(), outRetain, outProps));
                    channelsToFlush.add(channel);
                    emitDeliveryTrace(sourceClientId, session, topic, effectiveQos, outRetain, payload);
                    continue;
                }
                int packetId = inflightManager.nextOutboundPacketId(subscriber);
                if (effectiveQos == MqttQoS.AT_LEAST_ONCE.value()) {
                    inflightManager.trackInflightQos1(subscriber, packetId, topic, payload.toBytes());
                    channel.write(MqttPacketFactory.buildQos1PublishMessage(topic, payload.retainedSlice(), packetId, false, outRetain, outProps));
                    channelsToFlush.add(channel);
                    emitDeliveryTrace(sourceClientId, session, topic, effectiveQos, outRetain, payload);
                    continue;
                }
                inflightManager.trackInflightQos2(subscriber, packetId, topic, payload.toBytes());
                channel.write(MqttPacketFactory.buildQos2PublishMessage(topic, payload.retainedSlice(), packetId, false, outRetain, outProps));
                channelsToFlush.add(channel);
                emitDeliveryTrace(sourceClientId, session, topic, effectiveQos, outRetain, payload);
            }
            flushDeliveryChannels(channelsToFlush);
        } finally {
            ReferenceCountUtil.safeRelease(preEncodedV311);
            ReferenceCountUtil.safeRelease(preEncodedV5);
            channelsToFlush.clear();
        }
    }

    /** Number of QoS 0 messages dropped so far because a subscriber's socket buffer was full. */
    public long qos0DroppedNotWritable() {
        return qos0DroppedNotWritable.sum();
    }

    private void recordQos0DroppedNotWritable(String subscriber) {
        long dropped = qos0DroppedNotWritable.sum() + 1L;
        qos0DroppedNotWritable.increment();
        long previous = lastNotWritableLogCount.get();
        // On the first drop and then every 10_000th: one log line per burst of a sustained slow consumer.
        if ((dropped == 1L || dropped - previous >= 10_000L)
            && lastNotWritableLogCount.compareAndSet(previous, dropped)) {
            logger.warning("[ROUTE][BACKPRESSURE] dropped QoS 0 message for slow consumer clientId=" + subscriber
                + ", droppedSoFar=" + dropped);
        }
        logger.fine(() -> "[ROUTE][BACKPRESSURE] dropped QoS 0 message, clientId=" + subscriber);
    }

    private void emitDeliveryTrace(
        String sourceClientId,
        ClientSession session,
        String topic,
        int effectiveQos,
        boolean outRetain,
        RoutablePayload payload
    ) {
        LogTraceManager tracer = this.logTraceManager;
        if (tracer == null || session == null) {
            return;
        }
        tracer.emitLazy(
            "INFO",
            "mqtt_message_delivered",
            session.clientId(),
            () -> {
                Channel channel = session.channel();
                if (channel == null) {
                    return "";
                }
                SocketAddress remote = channel.remoteAddress();
                if (remote instanceof InetSocketAddress inet && inet.getAddress() != null) {
                    return inet.getAddress().getHostAddress();
                }
                return remote == null ? "" : remote.toString();
            },
            session::username,
            topic,
            effectiveQos,
            outRetain,
            () -> payload == null ? null : payload.toBytes(),
            () -> sourceClientId == null ? "" : "from=" + sourceClientId
        );
    }

    /**
     * Builds a fresh MQTT 5.0 properties container without mutating {@link MqttProperties#NO_PROPERTIES}.
     * Returns {@code null} if {@code expireAtMs} indicates the message has already expired.
     */
    static MqttProperties buildOutboundProperties(MqttProperties baseProps, int subscriptionId, long expireAtMs) {
        long remainingSeconds = -1L;
        if (expireAtMs > 0L) {
            long now = System.currentTimeMillis();
            if (expireAtMs <= now) {
                return null;
            }
            remainingSeconds = (expireAtMs - now + 999L) / 1000L;
        }
        boolean hasBase = hasAnyProperty(baseProps);
        if (!hasBase && subscriptionId <= 0 && remainingSeconds < 0L) {
            return MqttProperties.NO_PROPERTIES;
        }
        MqttProperties fresh = new MqttProperties();
        if (hasBase) {
            for (MqttProperties.MqttProperty<?> prop : baseProps.listAll()) {
                int id = prop.propertyId();
                if (id == MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL.value()
                    || id == MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER.value()) {
                    continue;
                }
                fresh.add(prop);
            }
        }
        if (remainingSeconds >= 0L) {
            fresh.add(new MqttProperties.IntegerProperty(
                MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL.value(),
                (int) Math.min(Integer.MAX_VALUE, remainingSeconds)
            ));
        }
        if (subscriptionId > 0) {
            fresh.add(new MqttProperties.IntegerProperty(
                MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER.value(),
                subscriptionId
            ));
        }
        return fresh;
    }

    private static boolean hasAnyProperty(MqttProperties properties) {
        // Netty MqttProperties.isEmpty() ignores userProperties and subscriptionIds.
        return properties != null && (!properties.isEmpty() || !properties.listAll().isEmpty());
    }

    private static boolean exceedsMaxPacketSize(int maxPacketSize, String topic, int payloadBytes) {
        if (maxPacketSize <= 0) {
            return false;
        }
        int estimatedTopicBytes = topic == null ? 0 : topic.getBytes(StandardCharsets.UTF_8).length;
        return estimatedTopicBytes + payloadBytes + 4 > maxPacketSize;
    }

    private static boolean supportsRawFrameWrite(Channel channel) {
        return channel != null && channel.pipeline().context(MqttEncoder.class) != null;
    }

    /**
     * Broker-wide loopback suppression ({@code jmqx.broker.publish.noLocalEnabled}), off by default because
     * it is not MQTT behavior: it hides a client's own publications from it even when it did not ask for
     * No Local.
     */
    private boolean shouldSkipLoopbackDelivery(String sourceClientId, String subscriber) {
        if (!publishNoLocalEnabled) {
            return false;
        }
        if (sourceClientId == null || sourceClientId.isBlank() || subscriber == null || subscriber.isBlank()) {
            return false;
        }
        return sourceClientId.equals(subscriber);
    }

    private ClientSession resolveActiveSubscriberSession(String subscriber) {
        Optional<ClientSession> sessionOptional = sessionRegistry.get(subscriber);
        if (sessionOptional.isEmpty()) {
            return null;
        }
        ClientSession session = sessionOptional.get();
        return session.channel() != null && session.channel().isActive() ? session : null;
    }

    private int resolveOutboundQos(int publishQos) {
        int normalized = publishQos >= MqttQoS.EXACTLY_ONCE.value()
            ? MqttQoS.EXACTLY_ONCE.value()
            : (publishQos >= MqttQoS.AT_LEAST_ONCE.value()
                ? MqttQoS.AT_LEAST_ONCE.value()
                : MqttQoS.AT_MOST_ONCE.value());
        return Math.min(normalized, maxAllowedQos);
    }

    private static void flushDeliveryChannels(Set<Channel> channelsToFlush) {
        for (Channel channel : channelsToFlush) {
            if (channel != null && channel.isActive()) {
                channel.flush();
            }
        }
    }

    private void selectSharedDeliveryTargets(
        Map<String, Set<String>> localSharedGroups,
        GlobalSubscriptionMatch globalMatch,
        Set<String> localSubscribers,
        Map<String, ClusterMessageDispatcher.DispatchTarget> remoteTargetPlans
    ) {
        Map<String, Set<String>> globalSharedGroups = globalMatch.sharedGroupToNodes();
        if (localSharedGroups.isEmpty() && globalSharedGroups.isEmpty()) {
            return;
        }
        Set<String> allGroups;
        if (globalSharedGroups.isEmpty()) {
            allGroups = localSharedGroups.keySet();
        } else if (localSharedGroups.isEmpty()) {
            allGroups = globalSharedGroups.keySet();
        } else {
            allGroups = new LinkedHashSet<>(globalSharedGroups.keySet());
            allGroups.addAll(localSharedGroups.keySet());
        }
        for (String group : allGroups) {
            Set<String> localCandidates = localSharedGroups.getOrDefault(group, Collections.emptySet());
            Set<String> globalNodes = globalSharedGroups.getOrDefault(group, Collections.emptySet());
            SharedDeliveryTarget target = selectSharedDeliveryTarget(group, localCandidates, globalNodes);
            if (target == null) {
                continue;
            }
            if (target.localClientId() != null) {
                localSubscribers.add(target.localClientId());
            } else if (target.remoteNodeId() != null) {
                mergeSharedTargetPlan(remoteTargetPlans, target.remoteNodeId(), group);
            }
        }
    }

    private void mergeSharedTargetPlan(
        Map<String, ClusterMessageDispatcher.DispatchTarget> remoteTargetPlans,
        String targetNodeId,
        String sharedGroup
    ) {
        if (targetNodeId == null || targetNodeId.isBlank() || targetNodeId.equals(nodeId)) {
            return;
        }
        ClusterMessageDispatcher.DispatchTarget oldPlan = remoteTargetPlans.get(targetNodeId);
        Set<String> mergedGroups = new LinkedHashSet<>();
        boolean includeNormal = false;
        if (oldPlan != null) {
            includeNormal = oldPlan.includeNormal();
            mergedGroups.addAll(oldPlan.sharedGroups());
        }
        if (sharedGroup != null && !sharedGroup.isBlank()) {
            mergedGroups.add(sharedGroup);
        }
        remoteTargetPlans.put(targetNodeId, new ClusterMessageDispatcher.DispatchTarget(includeNormal, mergedGroups));
    }

    private SharedDeliveryTarget selectSharedDeliveryTarget(
        String group,
        Set<String> localCandidates,
        Set<String> globalNodes
    ) {
        if (group == null || group.isBlank()) {
            return null;
        }
        boolean hasLocalCandidates = localCandidates != null && !localCandidates.isEmpty();
        List<String> orderedGlobalNodes = resolveOrderedGlobalNodes(group, globalNodes);
        List<String> nodeCandidates = buildNodeCandidates(orderedGlobalNodes, hasLocalCandidates);
        if (nodeCandidates.isEmpty()) {
            return null;
        }
        AtomicLong cursor = sharedGroupNodeRoundRobin.computeIfAbsent(group, ignored -> new AtomicLong(0));
        int start = Math.floorMod(cursor.getAndIncrement(), nodeCandidates.size());
        for (int i = 0; i < nodeCandidates.size(); i++) {
            String selectedNode = nodeCandidates.get((start + i) % nodeCandidates.size());
            if (selectedNode.equals(nodeId)) {
                String localClient = sharedSubscriptionManager.selectSubscriber(group, localCandidates, sessionRegistry);
                if (localClient != null) {
                    return SharedDeliveryTarget.local(localClient);
                }
                continue;
            }
            return SharedDeliveryTarget.remote(selectedNode);
        }
        return null;
    }

    private List<String> resolveOrderedGlobalNodes(String group, Set<String> globalNodes) {
        if (group == null || group.isBlank() || globalNodes == null || globalNodes.isEmpty()) {
            return Collections.emptyList();
        }
        int size = globalNodes.size();
        int hash = globalNodes.hashCode();
        SharedGroupNodeOrderSnapshot snapshot = sharedGroupNodeOrderSnapshots.get(group);
        if (snapshot != null && snapshot.matches(size, hash)) {
            return snapshot.orderedNodes();
        }
        List<String> ordered = new ArrayList<>(globalNodes.size());
        for (String node : globalNodes) {
            if (node != null && !node.isBlank()) {
                ordered.add(node);
            }
        }
        Collections.sort(ordered);
        List<String> immutableOrdered = Collections.unmodifiableList(ordered);
        sharedGroupNodeOrderSnapshots.put(group, new SharedGroupNodeOrderSnapshot(size, hash, immutableOrdered));
        return immutableOrdered;
    }

    private List<String> buildNodeCandidates(List<String> orderedGlobalNodes, boolean includeLocalNode) {
        if (!includeLocalNode) {
            return orderedGlobalNodes;
        }
        if (orderedGlobalNodes.isEmpty()) {
            return List.of(nodeId);
        }
        int index = Collections.binarySearch(orderedGlobalNodes, nodeId);
        if (index >= 0) {
            return orderedGlobalNodes;
        }
        int insertPosition = -index - 1;
        List<String> merged = new ArrayList<>(orderedGlobalNodes.size() + 1);
        merged.addAll(orderedGlobalNodes.subList(0, insertPosition));
        merged.add(nodeId);
        merged.addAll(orderedGlobalNodes.subList(insertPosition, orderedGlobalNodes.size()));
        return merged;
    }

    private RouteScratch prepareRouteScratch() {
        RouteScratch routeScratch = routeScratchHolder.get();
        routeScratch.clear();
        return routeScratch;
    }

    private record SharedGroupNodeOrderSnapshot(int size, int hash, List<String> orderedNodes) {
        private boolean matches(int currentSize, int currentHash) {
            return this.size == currentSize && this.hash == currentHash;
        }
    }

    private record CachedGlobalMatch(GlobalSubscriptionMatch match, long appliedLogIndex, long expireAtMs) {
        private boolean matches(long currentLogIndex, long now) {
            return this.appliedLogIndex == currentLogIndex && this.expireAtMs > now;
        }
    }

    private static final class RouteScratch {
        private final Set<String> localSubscribers = new LinkedHashSet<>();
        private final Map<String, Set<String>> localSharedSubscribers = new HashMap<>();
        private final Map<String, ClusterMessageDispatcher.DispatchTarget> remoteTargetPlans = new HashMap<>();

        Set<String> localSubscribers() {
            return localSubscribers;
        }

        Map<String, Set<String>> localSharedSubscribers() {
            return localSharedSubscribers;
        }

        Map<String, ClusterMessageDispatcher.DispatchTarget> remoteTargetPlans() {
            return remoteTargetPlans;
        }

        void clear() {
            localSubscribers.clear();
            localSharedSubscribers.clear();
            remoteTargetPlans.clear();
        }
    }

    private static final class DeliveryScratch {
        private final Set<Channel> channelsToFlush = new LinkedHashSet<>();

        Set<Channel> channelsToFlush() {
            return channelsToFlush;
        }
    }
}
