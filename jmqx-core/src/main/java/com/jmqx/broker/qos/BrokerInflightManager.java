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

package com.jmqx.broker.qos;

import com.jmqx.broker.core.BrokerTimerWheel;
import com.jmqx.broker.protocol.MqttPacketFactory;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.session.SessionState;
import com.jmqx.store.qos.Qos1InflightMessage;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InboundInflightMessage;
import com.jmqx.store.qos.Qos2InboundState;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.qos.Qos2OutboundInflightMessage;
import io.netty.channel.Channel;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.util.Timeout;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * QoS inflight state manager.
 * Handles packetId allocation, QoS 1/QoS 2 inbound/outbound state machines, O(1) timer-wheel retry scheduling, flow-control counting, and reconnect recovery.
 * Eliminates redundant cross-store deletes and DelayQueue zombie task buildup.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public class BrokerInflightManager {
    private static final int MAX_PACKET_ID = 0xFFFF;
    private static final long QOS1_RETRY_INTERVAL_MS = 5000L;
    private static final int QOS1_MAX_RETRIES = 3;
    private static final long QOS2_RETRY_INTERVAL_MS = 5000L;
    private static final int QOS2_MAX_RETRIES = 5;

    private final Qos1InflightStore qos1InflightStore;
    private final Qos2InflightStore qos2InflightStore;
    private final Logger logger;
    /** Inflight messages abandoned because the subscriber never acknowledged them despite retries. */
    private final java.util.concurrent.atomic.LongAdder inflightAbandonedAfterRetries =
        new java.util.concurrent.atomic.LongAdder();
    /** Packet ids of resumed messages waiting for a Receive Maximum slot, per client, in send order. */
    private final ConcurrentMap<String, Deque<Integer>> deferredOutboundByClient = new ConcurrentHashMap<>();
    private final BrokerTimerWheel timerWheel;
    private final boolean ownsTimerWheel;

    private volatile SessionRegistry sessionRegistry;
    private volatile Consumer<String> inflightSlotFreedListener;

    private final ConcurrentMap<String, AtomicInteger> outboundPacketIdByClient = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ConcurrentMap<Integer, OutboundInflightMessage>> outboundInflightByClient = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ConcurrentMap<Integer, Timeout>> retryTimeoutsByClient = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ConcurrentMap<Integer, Qos2InboundInflightMessage>> inboundQos2ByClient = new ConcurrentHashMap<>();

    public BrokerInflightManager(Qos1InflightStore qos1InflightStore, Qos2InflightStore qos2InflightStore, Logger logger) {
        this(qos1InflightStore, qos2InflightStore, logger, new BrokerTimerWheel(), true);
    }

    public BrokerInflightManager(
            Qos1InflightStore qos1InflightStore,
            Qos2InflightStore qos2InflightStore,
            Logger logger,
            BrokerTimerWheel timerWheel
    ) {
        this(qos1InflightStore, qos2InflightStore, logger, timerWheel == null ? new BrokerTimerWheel() : timerWheel, timerWheel == null);
    }

    private BrokerInflightManager(
            Qos1InflightStore qos1InflightStore,
            Qos2InflightStore qos2InflightStore,
            Logger logger,
            BrokerTimerWheel timerWheel,
            boolean ownsTimerWheel
    ) {
        this.qos1InflightStore = qos1InflightStore == null ? Qos1InflightStore.NOOP : qos1InflightStore;
        this.qos2InflightStore = qos2InflightStore == null ? Qos2InflightStore.NOOP : qos2InflightStore;
        this.logger = logger == null ? Logger.getLogger(BrokerInflightManager.class.getName()) : logger;
        this.timerWheel = timerWheel;
        this.ownsTimerWheel = ownsTimerWheel;
    }

    public void bindSessionRegistry(SessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    public void setInflightSlotFreedListener(Consumer<String> listener) {
        this.inflightSlotFreedListener = listener;
    }

    public long inflightAbandonedAfterRetries() {
        return inflightAbandonedAfterRetries.sum();
    }

    public int outboundInflightCount(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return 0;
        }
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient.get(clientId);
        return inflight == null ? 0 : inflight.size();
    }

    public boolean canSendOutbound(String clientId, int receiveMaximum) {
        if (receiveMaximum <= 0) {
            return true;
        }
        return outboundInflightCount(clientId) < receiveMaximum;
    }

    public void removeRuntimeState(String clientId) {
        if (clientId == null) {
            return;
        }
        cancelAllRetryTimeouts(clientId);
        outboundInflightByClient.remove(clientId);
        deferredOutboundByClient.remove(clientId);
        inboundQos2ByClient.remove(clientId);
        outboundPacketIdByClient.remove(clientId);
    }

    public void clearPersistentState(String clientId) {
        qos1InflightStore.removeClient(clientId);
        qos2InflightStore.removeInboundClient(clientId);
        qos2InflightStore.removeOutboundClient(clientId);
    }

    public int nextOutboundPacketId(String clientId) {
        AtomicInteger sequence = outboundPacketIdByClient.computeIfAbsent(clientId, ignored -> new AtomicInteger(0));
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient.get(clientId);
        for (int i = 0; i < MAX_PACKET_ID; i++) {
            int next = sequence.updateAndGet(current -> current >= MAX_PACKET_ID ? 1 : current + 1);
            if (next <= 0) {
                sequence.set(1);
                continue;
            }
            if (inflight == null || !inflight.containsKey(next)) {
                return next;
            }
        }
        int fallback = sequence.get();
        logger.warning(() -> "[INFLIGHT] no free packetId for clientId=" + clientId + ", fallbackPacketId=" + fallback);
        return fallback > 0 ? fallback : 1;
    }

    /**
     * Runs {@code task} after the QoS 1 inflight record of {@code clientId} submitted just before has
     * been written; used to delete the offline-queue copy of a message only once its inflight copy is
     * durable, closing a window in which a crash lost the message from both places.
     */
    public void runAfterQos1Persist(String clientId, Runnable task) {
        qos1InflightStore.runAfterPendingWrites(clientId, task);
    }

    /** Same contract as {@link #runAfterQos1Persist(String, Runnable)} for the QoS 2 outbound record. */
    public void runAfterQos2Persist(String clientId, Runnable task) {
        qos2InflightStore.runAfterPendingWrites(clientId, task);
    }

    public void trackInflightQos1(String clientId, int packetId, String topic, byte[] payload) {
        byte[] copy = payload == null ? new byte[0] : payload.clone();
        OutboundInflightMessage inflightMessage = OutboundInflightMessage.qos1(topic, copy, System.currentTimeMillis(), 0);
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient
                .computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>());
        putOutboundInflight(clientId, packetId, inflightMessage, inflight);
    }

    public void trackInflightQos2(String clientId, int packetId, String topic, byte[] payload) {
        byte[] copy = payload == null ? new byte[0] : payload.clone();
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient
                .computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>());
        putOutboundInflight(clientId, packetId, OutboundInflightMessage.qos2WaitPubRec(topic, copy, System.currentTimeMillis()), inflight);
    }

    public void saveInboundQos2(String clientId, int packetId, String topic, byte[] payload, boolean retain) {
        saveInboundQos2(clientId, packetId, topic, payload, retain, 0L, MqttProperties.NO_PROPERTIES);
    }

    /** The expiry and MQTT 5 properties are kept with the message until PUBREL releases it. */
    public void saveInboundQos2(
        String clientId,
        int packetId,
        String topic,
        byte[] payload,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        if (clientId == null || clientId.isBlank() || packetId <= 0) {
            return;
        }
        ConcurrentMap<Integer, Qos2InboundInflightMessage> pending = inboundQos2ByClient
                .computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>());
        Qos2InboundInflightMessage existing = pending.get(packetId);
        if (existing == null) {
            existing = qos2InflightStore.getInbound(clientId, packetId).orElse(null);
            if (existing != null) {
                pending.putIfAbsent(packetId, existing);
            }
        }
        if (existing != null && existing.inboundState() == Qos2InboundState.WAIT_PUBREL) {
            return;
        }
        Qos2InboundInflightMessage message = Qos2InboundInflightMessage.waitingPubRel(
                packetId,
                topic,
                payload == null ? new byte[0] : payload.clone(),
                retain,
                expireAtMs,
                mqtt5Properties
        );
        pending.put(packetId, message);
        qos2InflightStore.saveInbound(clientId, message);
    }

    public void onPubAck(String clientId, int packetId) {
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient.get(clientId);
        if (inflight == null) {
            qos1InflightStore.remove(clientId, packetId);
            return;
        }
        OutboundInflightMessage existing = inflight.get(packetId);
        if (existing == null || existing.qos() != MqttQoS.AT_LEAST_ONCE.value()) {
            return;
        }
        removeOutboundInflight(clientId, packetId, MqttQoS.AT_LEAST_ONCE.value(), inflight);
        if (inflight.isEmpty()) {
            outboundInflightByClient.remove(clientId, inflight);
        }
        notifySlotFreed(clientId);
    }

    public boolean onPubRec(String clientId, int packetId) {
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient.get(clientId);
        if (inflight == null) {
            return false;
        }
        OutboundInflightMessage existing = inflight.get(packetId);
        if (existing == null || existing.qos() != MqttQoS.EXACTLY_ONCE.value()) {
            return false;
        }
        if (existing.qos2State() == Qos2State.WAIT_PUBCOMP) {
            return true;
        }
        if (existing.qos2State() != Qos2State.WAIT_PUBREC) {
            return false;
        }
        OutboundInflightMessage next = existing.toQos2WaitPubComp(System.currentTimeMillis());
        putOutboundInflight(clientId, packetId, next, inflight);
        return true;
    }

    public InboundQos2ReleaseDecision onPubRel(String clientId, int packetId) {
        Qos2InboundInflightMessage inbound = getInboundQos2(clientId, packetId);
        if (inbound == null) {
            return InboundQos2ReleaseDecision.missing();
        }
        if (inbound.inboundState() == Qos2InboundState.COMPLETED) {
            return InboundQos2ReleaseDecision.completed();
        }
        return InboundQos2ReleaseDecision.process(new InboundQos2Publish(
                inbound.topic(),
                inbound.payload() == null ? new byte[0] : inbound.payload().clone(),
                inbound.retain(),
                inbound.expireAtMs(),
                inbound.mqtt5Properties()
        ));
    }

    public void markInboundQos2Completed(String clientId, int packetId) {
        if (clientId == null || clientId.isBlank() || packetId <= 0) {
            return;
        }
        Qos2InboundInflightMessage current = getInboundQos2(clientId, packetId);
        if (current == null || current.inboundState() == Qos2InboundState.COMPLETED) {
            return;
        }
        Qos2InboundInflightMessage completed = current.toCompleted();
        ConcurrentMap<Integer, Qos2InboundInflightMessage> pending = inboundQos2ByClient
                .computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>());
        pending.put(packetId, completed);
        qos2InflightStore.saveInbound(clientId, completed);
    }

    public void removeInboundQos2(String clientId, int packetId) {
        if (clientId == null || clientId.isBlank() || packetId <= 0) {
            return;
        }
        ConcurrentMap<Integer, Qos2InboundInflightMessage> pending = inboundQos2ByClient.get(clientId);
        if (pending != null) {
            pending.remove(packetId);
            if (pending.isEmpty()) {
                inboundQos2ByClient.remove(clientId, pending);
            }
        }
        qos2InflightStore.removeInbound(clientId, packetId);
    }

    public void onPubComp(String clientId, int packetId) {
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient.get(clientId);
        if (inflight == null) {
            return;
        }
        OutboundInflightMessage existing = inflight.get(packetId);
        if (existing == null || existing.qos() != MqttQoS.EXACTLY_ONCE.value()
                || existing.qos2State() != Qos2State.WAIT_PUBCOMP) {
            return;
        }
        removeOutboundInflight(clientId, packetId, MqttQoS.EXACTLY_ONCE.value(), inflight);
        if (inflight.isEmpty()) {
            outboundInflightByClient.remove(clientId, inflight);
        }
        notifySlotFreed(clientId);
    }

    /**
     * Legacy periodic entrypoint retained for compatibility: retries are driven by BrokerTimerWheel; this only ensures sessionRegistry is bound.
     */
    public void retryInflight(SessionRegistry sessionRegistry) {
        if (this.sessionRegistry == null && sessionRegistry != null) {
            this.sessionRegistry = sessionRegistry;
        }
    }

    public void restoreInflightState(String clientId, boolean sessionPresent, Channel channel) {
        restoreInflightState(clientId, sessionPresent, channel, SessionState.DEFAULT_RECEIVE_MAXIMUM);
    }

    /**
     * @param receiveMaximum the Receive Maximum of the new connection: resumed messages count toward it
     *                       (MQTT-4.9.0-1), so only that many are sent now and the rest as acknowledgements
     *                       free slots
     */
    public void restoreInflightState(String clientId, boolean sessionPresent, Channel channel, int receiveMaximum) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        if (!sessionPresent) {
            clearPersistentState(clientId);
            removeRuntimeState(clientId);
            return;
        }
        restoreInboundQos2State(clientId);
        restoreOutboundInflightState(clientId, channel, receiveMaximum > 0 ? receiveMaximum : SessionState.DEFAULT_RECEIVE_MAXIMUM);
    }

    /** Number of resumed messages still waiting for a free Receive Maximum slot. */
    public int deferredInflightCount(String clientId) {
        Deque<Integer> deferred = deferredOutboundByClient.get(clientId);
        return deferred == null ? 0 : deferred.size();
    }

    public boolean hasPersistedSessionState(String clientId, SubscriptionRegistry subscriptionRegistry) {
        if (clientId == null || clientId.isBlank()) {
            return false;
        }
        if (subscriptionRegistry != null && !subscriptionRegistry.findSubscriptions(clientId).isEmpty()) {
            return true;
        }
        if (qos1InflightStore.maxPacketId(clientId) > 0) {
            return true;
        }
        if (qos2InflightStore.maxOutboundPacketId(clientId) > 0) {
            return true;
        }
        return !qos2InflightStore.listInbound(clientId).isEmpty();
    }

    public void close() {
        for (ConcurrentMap<Integer, Timeout> clientTimeouts : retryTimeoutsByClient.values()) {
            for (Timeout timeout : clientTimeouts.values()) {
                timeout.cancel();
            }
            clientTimeouts.clear();
        }
        retryTimeoutsByClient.clear();
        if (ownsTimerWheel) {
            timerWheel.stop();
        }
        qos1InflightStore.close();
        qos2InflightStore.close();
    }

    private void onRetryTick(String clientId, int packetId, long expectedLastSentAtMs) {
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient.get(clientId);
        if (inflight == null) {
            return;
        }
        OutboundInflightMessage entry = inflight.get(packetId);
        if (entry == null) {
            if (inflight.isEmpty()) {
                outboundInflightByClient.remove(clientId, inflight);
            }
            return;
        }
        if (entry.lastSentAtMs() != expectedLastSentAtMs) {
            return;
        }
        long now = System.currentTimeMillis();
        SessionRegistry registry = this.sessionRegistry;
        ClientSession session = registry == null ? null : registry.get(clientId).orElse(null);
        Channel channel = session == null ? null : session.channel();
        if (channel == null || !channel.isActive()) {
            // Do not consume retry attempts while offline; defer in the timer wheel until reconnect
            scheduleRetry(clientId, packetId, entry);
            return;
        }
        if (reachRetryLimit(entry)) {
            // The subscriber never acknowledged: the message is abandoned. This is a delivery failure and
            // must be visible; it used to disappear without a trace.
            inflightAbandonedAfterRetries.increment();
            logger.warning(() -> "[INFLIGHT] " + (entry.qos() == MqttQoS.EXACTLY_ONCE.value() ? "QoS2" : "QoS1")
                + " message abandoned after " + entry.retryCount() + " retries, clientId=" + clientId
                + ", packetId=" + packetId + ", topic=" + entry.topic());
            removeOutboundInflight(clientId, packetId, entry.qos(), inflight);
            if (inflight.isEmpty()) {
                outboundInflightByClient.remove(clientId, inflight);
            }
            notifySlotFreed(clientId);
            return;
        }
    }

    /**
     * (Re)sends one inflight message. Returns false without touching anything when the channel is not
     * writable, so the caller can retry later instead of growing the subscriber's buffer.
     */
    private boolean sendInflightEntry(
        String clientId,
        OutboundInflightMessage entry,
        int packetId,
        Channel channel,
        ConcurrentMap<Integer, OutboundInflightMessage> inflight,
        long now
    ) {
        if (channel == null || !channel.isActive()) {
            return false;
        }
        if (entry.qos() == MqttQoS.AT_LEAST_ONCE.value()) {
            if (!channel.isWritable()) {
                return false;
            }
            channel.writeAndFlush(MqttPacketFactory.buildQos1PublishMessage(entry.topic(), entry.payload(), packetId, true));
            putOutboundInflight(clientId, packetId, entry.nextQos1Retry(now), inflight);
            return true;
        }
        if (entry.qos() == MqttQoS.EXACTLY_ONCE.value()) {
            if (entry.qos2State() == Qos2State.WAIT_PUBCOMP) {
                channel.writeAndFlush(MqttPacketFactory.buildPubRelMessage(packetId));
            } else {
                if (!channel.isWritable()) {
                    return false;
                }
                channel.writeAndFlush(MqttPacketFactory.buildQos2PublishMessage(entry.topic(), entry.payload(), packetId, true));
            }
            putOutboundInflight(clientId, packetId, entry.nextQos2Retry(now), inflight);
            return true;
        }
        return false;
    }

    private void restoreOutboundInflightState(String clientId, Channel channel, int receiveMaximum) {
        cancelAllRetryTimeouts(clientId);
        deferredOutboundByClient.remove(clientId);
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = new ConcurrentHashMap<>();
        outboundInflightByClient.put(clientId, inflight);
        int maxPacketId = 0;
        long now = System.currentTimeMillis();
        int[] budget = {receiveMaximum};
        Deque<Integer> deferred = new ArrayDeque<>();
        for (Qos1InflightMessage message : qos1InflightStore.listByClient(clientId)) {
            if (message == null || message.packetId() <= 0 || message.topic() == null || message.topic().isBlank()) {
                continue;
            }
            byte[] payload = message.payload() == null ? new byte[0] : message.payload().clone();
            OutboundInflightMessage restored = OutboundInflightMessage.qos1(
                    message.topic(), payload, now, Math.max(0, message.retryCount()));
            inflight.put(message.packetId(), restored);
            maxPacketId = Math.max(maxPacketId, message.packetId());
            if (budget[0] > 0 && channel != null && channel.isActive()) {
                budget[0]--;
                putOutboundInflight(clientId, message.packetId(), restored, inflight);
                channel.writeAndFlush(MqttPacketFactory.buildQos1PublishMessage(restored.topic(), restored.payload(), message.packetId(), true));
            } else {
                deferred.addLast(message.packetId());
            }
        }
        for (Qos2OutboundInflightMessage message : qos2InflightStore.listOutbound(clientId)) {
            if (message == null || message.packetId() <= 0 || message.topic() == null || message.topic().isBlank()) {
                continue;
            }
            Qos2State state = Qos2State.fromCode(message.state());
            byte[] payload = message.payload() == null ? new byte[0] : message.payload().clone();
            OutboundInflightMessage restored = OutboundInflightMessage.qos2(message.topic(), payload, state, now);
            inflight.put(message.packetId(), restored);
            maxPacketId = Math.max(maxPacketId, message.packetId());
            if (budget[0] > 0 && channel != null && channel.isActive()) {
                budget[0]--;
                putOutboundInflight(clientId, message.packetId(), restored, inflight);
                if (state == Qos2State.WAIT_PUBREC) {
                    channel.writeAndFlush(MqttPacketFactory.buildQos2PublishMessage(restored.topic(), restored.payload(), message.packetId(), true));
                } else {
                    channel.writeAndFlush(MqttPacketFactory.buildPubRelMessage(message.packetId()));
                }
            } else {
                deferred.addLast(message.packetId());
            }
        }
        if (inflight.isEmpty()) {
            outboundPacketIdByClient.remove(clientId);
            outboundInflightByClient.remove(clientId, inflight);
            return;
        }
        if (!deferred.isEmpty() && channel != null && channel.isActive()) {
            deferredOutboundByClient.put(clientId, deferred);
        }
        if (maxPacketId > 0) {
            int restoredMaxPacketId = maxPacketId;
            AtomicInteger sequence = outboundPacketIdByClient.computeIfAbsent(clientId, ignored -> new AtomicInteger(0));
            sequence.updateAndGet(current -> Math.max(current, restoredMaxPacketId));
        }
    }

    private void restoreInboundQos2State(String clientId) {
        ConcurrentMap<Integer, Qos2InboundInflightMessage> inbound = new ConcurrentHashMap<>();
        for (Qos2InboundInflightMessage message : qos2InflightStore.listInbound(clientId)) {
            if (message == null || message.packetId() <= 0 || message.topic() == null || message.topic().isBlank()) {
                continue;
            }
            inbound.put(message.packetId(), message);
        }
        if (inbound.isEmpty()) {
            inboundQos2ByClient.remove(clientId);
            return;
        }
        inboundQos2ByClient.put(clientId, inbound);
    }

    private Qos2InboundInflightMessage getInboundQos2(String clientId, int packetId) {
        if (clientId == null || clientId.isBlank() || packetId <= 0) {
            return null;
        }
        ConcurrentMap<Integer, Qos2InboundInflightMessage> pending = inboundQos2ByClient
                .computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>());
        Qos2InboundInflightMessage current = pending.get(packetId);
        if (current != null) {
            return current;
        }
        Qos2InboundInflightMessage restored = qos2InflightStore.getInbound(clientId, packetId).orElse(null);
        if (restored != null) {
            pending.putIfAbsent(packetId, restored);
            return pending.get(packetId);
        }
        if (pending.isEmpty()) {
            inboundQos2ByClient.remove(clientId, pending);
        }
        return null;
    }

    private void putOutboundInflight(
            String clientId,
            int packetId,
            OutboundInflightMessage message,
            ConcurrentMap<Integer, OutboundInflightMessage> inflight
    ) {
        if (clientId == null || clientId.isBlank() || packetId <= 0 || message == null || inflight == null) {
            return;
        }
        inflight.put(packetId, message);
        scheduleRetry(clientId, packetId, message);
        if (message.qos() == MqttQoS.AT_LEAST_ONCE.value()) {
            qos1InflightStore.save(clientId, new Qos1InflightMessage(
                    packetId,
                    message.topic(),
                    message.payload() == null ? new byte[0] : message.payload().clone(),
                    message.lastSentAtMs(),
                    Math.max(0, message.retryCount())
            ));
            return;
        }
        qos2InflightStore.saveOutbound(clientId, new Qos2OutboundInflightMessage(
                packetId,
                message.topic(),
                message.payload() == null ? new byte[0] : message.payload().clone(),
                message.qos2State() == null ? Qos2State.WAIT_PUBREC.code() : message.qos2State().code(),
                message.lastSentAtMs()
        ));
    }

    private void removeOutboundInflight(
            String clientId,
            int packetId,
            int qos,
            ConcurrentMap<Integer, OutboundInflightMessage> inflight
    ) {
        cancelRetryTimeout(clientId, packetId);
        if (inflight != null) {
            inflight.remove(packetId);
        }
        if (qos == MqttQoS.AT_LEAST_ONCE.value()) {
            qos1InflightStore.remove(clientId, packetId);
        } else if (qos == MqttQoS.EXACTLY_ONCE.value()) {
            qos2InflightStore.removeOutbound(clientId, packetId);
        }
    }

    /** Each acknowledgement frees exactly one Receive Maximum slot, so exactly one deferred message goes out. */
    private void sendOneDeferredInflight(String clientId) {
        Deque<Integer> deferred = deferredOutboundByClient.get(clientId);
        if (deferred == null) {
            return;
        }
        ConcurrentMap<Integer, OutboundInflightMessage> inflight = outboundInflightByClient.get(clientId);
        if (inflight == null) {
            deferredOutboundByClient.remove(clientId, deferred);
            return;
        }
        Integer packetId = deferred.pollFirst();
        if (packetId == null) {
            deferredOutboundByClient.remove(clientId, deferred);
            return;
        }
        if (deferred.isEmpty()) {
            deferredOutboundByClient.remove(clientId, deferred);
        }
        OutboundInflightMessage entry = inflight.get(packetId);
        if (entry == null) {
            return;
        }
        SessionRegistry registry = this.sessionRegistry;
        ClientSession session = registry == null ? null : registry.get(clientId).orElse(null);
        Channel channel = session == null ? null : session.channel();
        if (channel == null || !channel.isActive()) {
            return;
        }
        if (!sendInflightEntry(clientId, entry, packetId, channel, inflight, System.currentTimeMillis())) {
            // Buffer full: it is sent again by the regular retry once it drains.
            putOutboundInflight(clientId, packetId, entry, inflight);
        }
    }

    private void scheduleRetry(String clientId, int packetId, OutboundInflightMessage message) {
        if (clientId == null || clientId.isBlank() || packetId <= 0 || message == null) {
            return;
        }
        if (message.qos() != MqttQoS.AT_LEAST_ONCE.value() && message.qos() != MqttQoS.EXACTLY_ONCE.value()) {
            return;
        }
        long expectedLastSentAtMs = message.lastSentAtMs();
        long delayMs = retryIntervalMs(message);
        Timeout next = timerWheel.schedule(() -> onRetryTick(clientId, packetId, expectedLastSentAtMs), delayMs);
        if (next == null) {
            return;
        }
        ConcurrentMap<Integer, Timeout> clientTimeouts = retryTimeoutsByClient
                .computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>());
        Timeout previous = clientTimeouts.put(packetId, next);
        if (previous != null) {
            previous.cancel();
        }
    }

    private void cancelRetryTimeout(String clientId, int packetId) {
        ConcurrentMap<Integer, Timeout> clientTimeouts = retryTimeoutsByClient.get(clientId);
        if (clientTimeouts == null) {
            return;
        }
        Timeout removed = clientTimeouts.remove(packetId);
        if (removed != null) {
            removed.cancel();
        }
        if (clientTimeouts.isEmpty()) {
            retryTimeoutsByClient.remove(clientId, clientTimeouts);
        }
    }

    private void cancelAllRetryTimeouts(String clientId) {
        ConcurrentMap<Integer, Timeout> clientTimeouts = retryTimeoutsByClient.remove(clientId);
        if (clientTimeouts == null) {
            return;
        }
        for (Timeout timeout : clientTimeouts.values()) {
            timeout.cancel();
        }
        clientTimeouts.clear();
    }

    private void notifySlotFreed(String clientId) {
        sendOneDeferredInflight(clientId);
        Consumer<String> listener = this.inflightSlotFreedListener;
        if (listener != null) {
            listener.accept(clientId);
        }
    }

    private static long retryIntervalMs(OutboundInflightMessage message) {
        if (message == null) {
            return QOS1_RETRY_INTERVAL_MS;
        }
        return message.qos() == MqttQoS.EXACTLY_ONCE.value() ? QOS2_RETRY_INTERVAL_MS : QOS1_RETRY_INTERVAL_MS;
    }

    private static boolean reachRetryLimit(OutboundInflightMessage message) {
        if (message == null) {
            return true;
        }
        if (message.qos() == MqttQoS.EXACTLY_ONCE.value()) {
            return message.retryCount() >= QOS2_MAX_RETRIES;
        }
        return message.retryCount() >= QOS1_MAX_RETRIES;
    }

    public record InboundQos2ReleaseDecision(InboundQos2Publish publish, boolean alreadyCompleted) {
        public static InboundQos2ReleaseDecision process(InboundQos2Publish publish) {
            return new InboundQos2ReleaseDecision(publish, false);
        }

        public static InboundQos2ReleaseDecision completed() {
            return new InboundQos2ReleaseDecision(null, true);
        }

        public static InboundQos2ReleaseDecision missing() {
            return new InboundQos2ReleaseDecision(null, false);
        }

        public boolean shouldProcess() {
            return publish != null;
        }

        /** True when no inbound QoS 2 state exists for the packet id at all. */
        public boolean isMissing() {
            return publish == null && !alreadyCompleted;
        }

        public boolean shouldCleanupAfterAck() {
            return publish != null || alreadyCompleted;
        }
    }
}
