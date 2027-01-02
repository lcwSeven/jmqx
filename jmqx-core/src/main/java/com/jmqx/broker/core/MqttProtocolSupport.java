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

import com.jmqx.broker.protocol.TopicAliasTable;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttSubscribeMessage;
import io.netty.util.AttributeKey;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Shared Netty channel attribute keys, MQTT protocol constants, event-loop helpers,
 * and MQTT 5.0 property utilities used across broker protocol processors.
 */
final class MqttProtocolSupport {
    static final AttributeKey<String> CLIENT_ID = AttributeKey.valueOf("jmqx.clientId");
    static final AttributeKey<Boolean> CLEAN_START = AttributeKey.valueOf("jmqx.cleanStart");
    static final AttributeKey<String> WS_USERNAME = AttributeKey.valueOf("jmqx.ws.username");
    static final AttributeKey<String> CONNECTION_TYPE = AttributeKey.valueOf("jmqx.connectionType");
    static final AttributeKey<Boolean> GRACEFUL_DISCONNECT = AttributeKey.valueOf("jmqx.gracefulDisconnect");
    static final AttributeKey<WillMessage> WILL_MESSAGE = AttributeKey.valueOf("jmqx.willMessage");
    static final AttributeKey<Boolean> CONNECT_IN_PROGRESS = AttributeKey.valueOf("jmqx.connectInProgress");
    static final AttributeKey<TopicAliasTable> TOPIC_ALIAS_TABLE = AttributeKey.valueOf("jmqx.topicAliasTable");
    static final AttributeKey<ChannelTaskSequencer> PUBLISH_TASK_SEQUENCER =
        AttributeKey.valueOf("jmqx.publishTaskSequencer");
    // Guards disconnect cleanup so it runs once per channel even when both exceptionCaught and channelInactive fire.
    static final AttributeKey<AtomicBoolean> DISCONNECT_HANDLED =
        AttributeKey.valueOf("jmqx.disconnectHandled");

    static final int DEFAULT_TOPIC_ALIAS_MAXIMUM = 64;
    static final byte DISCONNECT_WITH_WILL_REASON_CODE = 0x04;
    /** MQTT 5.0 reason code "Packet Identifier not found" for PUBCOMP. */
    static final byte PACKET_IDENTIFIER_NOT_FOUND = (byte) 0x92;
    /** MQTT 5.0 reason code "Protocol Error". */
    static final byte PROTOCOL_ERROR = (byte) 0x82;
    /** MQTT 5.0 reason code "Session taken over" sent to the displaced connection. */
    static final byte SESSION_TAKEN_OVER = (byte) 0x8E;
    /** MQTT 5.0 SUBACK reason code "Topic Filter invalid". */
    static final int SUBACK_TOPIC_FILTER_INVALID = 0x8F;
    /** MQTT 5.0 SUBACK reason code "Shared Subscriptions not supported". */
    static final int SUBACK_SHARED_NOT_SUPPORTED = 0x9E;

    static final String DASHBOARD_TOPIC_PREFIX = "$SYS/dashboard/";
    /** Client id prefix reserved for the admin console's live-data connection ("admin-<random>"). */
    static final String DASHBOARD_CLIENT_ID_PREFIX = "admin-";
    static final long SESSION_EXPIRY_IMMEDIATE = 0L;

    private MqttProtocolSupport() {
    }

    static String currentClientId(Channel channel) {
        String clientId = channel.attr(CLIENT_ID).get();
        if (clientId == null || clientId.isBlank()) {
            return null;
        }
        return clientId;
    }

    static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }

    static int normalizeQos(int qos) {
        if (qos <= MqttQoS.AT_MOST_ONCE.value()) {
            return MqttQoS.AT_MOST_ONCE.value();
        }
        if (qos >= MqttQoS.EXACTLY_ONCE.value()) {
            return MqttQoS.EXACTLY_ONCE.value();
        }
        return qos;
    }

    static boolean shouldRejectWhileConnectPending(Channel channel, MqttMessageType messageType) {
        if (messageType == MqttMessageType.CONNECT) {
            return false;
        }
        return currentClientId(channel) == null
            && channel.hasAttr(CONNECT_IN_PROGRESS)
            && Boolean.TRUE.equals(channel.attr(CONNECT_IN_PROGRESS).get());
    }

    static CompletableFuture<Void> executeOnEventLoopIfNeeded(ChannelHandlerContext ctx, Runnable task) {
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

    static CompletableFuture<Void> executeOnEventLoop(ChannelHandlerContext ctx, Runnable task) {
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

    static ChannelTaskSequencer publishSequencer(Channel channel) {
        ChannelTaskSequencer existing = channel.attr(PUBLISH_TASK_SEQUENCER).get();
        if (existing != null) {
            return existing;
        }
        ChannelTaskSequencer created = new ChannelTaskSequencer();
        ChannelTaskSequencer raced = channel.attr(PUBLISH_TASK_SEQUENCER).setIfAbsent(created);
        return raced == null ? created : raced;
    }

    /**
     * The admin console's live-data connection authenticates with a scoped token and connects as
     * {@code admin-<random>}. Its superuser powers are limited to the dashboard feed: it may subscribe
     * below {@code $SYS/dashboard/} and nothing else, and it never publishes.
     */
    static boolean isDashboardSession(String clientId, boolean superuser) {
        return superuser && clientId != null && clientId.startsWith(DASHBOARD_CLIENT_ID_PREFIX);
    }

    static boolean isDashboardFeedTopic(String topic) {
        return topic != null && topic.startsWith(DASHBOARD_TOPIC_PREFIX);
    }

    /**
     * Clients never publish to server-owned topics: {@code $SYS/} carries broker telemetry and
     * {@code $share/} is only a subscription namespace. This holds even for superusers.
     */
    static boolean isClientPublishForbidden(String topic) {
        return topic != null && (topic.startsWith("$SYS/") || topic.startsWith("$share/"));
    }

    static int extractSubscriptionIdentifier(MqttSubscribeMessage message) {
        if (message == null || message.idAndPropertiesVariableHeader() == null) {
            return 0;
        }
        return readIntProperty(
            message.idAndPropertiesVariableHeader().properties(),
            MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER,
            0
        );
    }

    static long extractMessageExpiryAtMs(MqttProperties properties) {
        long seconds = readLongProperty(properties, MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL, 0L);
        if (seconds <= 0L) {
            return 0L;
        }
        long maxSeconds = (Long.MAX_VALUE - System.currentTimeMillis()) / 1000L;
        return seconds >= maxSeconds ? Long.MAX_VALUE : System.currentTimeMillis() + seconds * 1000L;
    }

    static MqttProperties extractForwardablePublishProperties(MqttProperties source) {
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

    static Map<String, String> extractUserPropertyMap(MqttProperties properties) {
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

    static boolean hasAnyProperty(MqttProperties properties) {
        return properties != null && (!properties.isEmpty() || !properties.listAll().isEmpty());
    }

    static int readIntProperty(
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

    static long readLongProperty(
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

    static List<String> parseBridgeTopicFilters(String raw) {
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

    /** Callback used to publish Will messages and system lifecycle events back through the broker pipeline. */
    @FunctionalInterface
    interface InternalPublishCallback {
        void publish(
            String sourceClientId,
            String topic,
            byte[] payload,
            int qos,
            boolean retain,
            long expireAtMs,
            MqttProperties mqtt5Properties
        );

        default void publish(String sourceClientId, String topic, byte[] payload, int qos, boolean retain) {
            publish(sourceClientId, topic, payload, qos, retain, 0L, MqttProperties.NO_PROPERTIES);
        }
    }

    /** Serializes async per-channel publish ACL tasks in arrival order without blocking the EventLoop. */
    static final class ChannelTaskSequencer {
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
}
