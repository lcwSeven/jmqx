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

import io.netty.channel.Channel;
import io.netty.handler.codec.mqtt.MqttQoS;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;

/**
 * Publishes client lifecycle {@code $SYS} events and caches host IP resolution.
 *
 * <p>Lifecycle JSON formatting and routing are skipped completely when neither a subscriber
 * nor a bridge rule matches the event topic.</p>
 */
public final class BrokerEventPublisher {
    private static final String TOPIC_CLIENT_CONNECTED = "$SYS/jmqx/events/client/connected";
    private static final String TOPIC_CLIENT_DISCONNECTED = "$SYS/jmqx/events/client/disconnected";
    private static final String DASHBOARD_TOPIC_PREFIX = "$SYS/dashboard/";

    private final PublishRouter publishRouter;
    private final String dashboardClusterId;
    private final String nodeId;
    private final String dashboardConnectedTopic;
    private final String dashboardDisconnectedTopic;
    private final Predicate<String> bridgeTopicPredicate;
    private final String cachedDefaultNodeIp;

    public BrokerEventPublisher(
        PublishRouter publishRouter,
        String dashboardClusterId,
        String nodeId,
        Predicate<String> bridgeTopicPredicate
    ) {
        this.publishRouter = publishRouter;
        this.dashboardClusterId = (dashboardClusterId == null || dashboardClusterId.isBlank())
            ? "default"
            : dashboardClusterId.trim();
        this.nodeId = (nodeId == null || nodeId.isBlank()) ? "node-1" : nodeId;
        this.dashboardConnectedTopic = DASHBOARD_TOPIC_PREFIX + this.dashboardClusterId + "/client/connected";
        this.dashboardDisconnectedTopic = DASHBOARD_TOPIC_PREFIX + this.dashboardClusterId + "/client/disconnected";
        this.bridgeTopicPredicate = bridgeTopicPredicate == null ? topic -> false : bridgeTopicPredicate;
        this.cachedDefaultNodeIp = resolveDefaultHostIp();
    }

    public void publishClientConnected(
        String clientId,
        String clientIp,
        String username,
        String connectionType,
        String serviceNodeIp,
        int keepAliveSeconds,
        LifecycleEventSink sink
    ) {
        publishPair(
            TOPIC_CLIENT_CONNECTED,
            dashboardConnectedTopic,
            clientId,
            clientIp,
            username,
            connectionType,
            serviceNodeIp,
            keepAliveSeconds,
            "connected",
            sink
        );
    }

    public void publishClientDisconnected(
        String clientId,
        String clientIp,
        String username,
        String connectionType,
        String serviceNodeIp,
        int keepAliveSeconds,
        boolean gracefulDisconnect,
        LifecycleEventSink sink
    ) {
        publishPair(
            TOPIC_CLIENT_DISCONNECTED,
            dashboardDisconnectedTopic,
            clientId,
            clientIp,
            username,
            connectionType,
            serviceNodeIp,
            keepAliveSeconds,
            gracefulDisconnect ? "graceful" : "unexpected",
            sink
        );
    }

    public String resolveClientIp(Channel channel) {
        if (channel == null) {
            return "unknown";
        }
        SocketAddress remote = channel.remoteAddress();
        if (remote instanceof InetSocketAddress socketAddress) {
            InetAddress address = socketAddress.getAddress();
            if (address != null) {
                return address.getHostAddress();
            }
            return socketAddress.getHostString();
        }
        return "unknown";
    }

    public String resolveServiceNodeIp(Channel channel) {
        String preferred = System.getProperty("jmqx.node.ip");
        if (preferred == null || preferred.isBlank()) {
            preferred = System.getenv("JMQX_NODE_IP");
        }
        if (preferred != null && !preferred.isBlank()) {
            return preferred.trim();
        }
        if (channel != null && channel.localAddress() instanceof InetSocketAddress inetSocketAddress) {
            InetAddress inetAddress = inetSocketAddress.getAddress();
            if (inetAddress != null && !inetAddress.isAnyLocalAddress()) {
                return inetAddress.getHostAddress();
            }
        }
        return cachedDefaultNodeIp;
    }

    private void publishPair(
        String sysTopic,
        String dashboardTopic,
        String clientId,
        String clientIp,
        String username,
        String connectionType,
        String serviceNodeIp,
        int keepAliveSeconds,
        String eventType,
        LifecycleEventSink sink
    ) {
        boolean sendSys = shouldEmit(sysTopic);
        boolean sendDashboard = shouldEmit(dashboardTopic);
        if (!sendSys && !sendDashboard) {
            return;
        }
        byte[] payloadBytes = buildEventPayload(
            dashboardClusterId,
            nodeId,
            clientId,
            clientIp,
            username,
            connectionType,
            serviceNodeIp,
            keepAliveSeconds,
            eventType
        );
        if (sendSys) {
            sink.publish(sysTopic, payloadBytes, MqttQoS.AT_MOST_ONCE.value());
        }
        if (sendDashboard) {
            sink.publish(dashboardTopic, payloadBytes, MqttQoS.AT_MOST_ONCE.value());
        }
    }

    private boolean shouldEmit(String topic) {
        return publishRouter.hasAnySubscriber(topic) || bridgeTopicPredicate.test(topic);
    }

    private static byte[] buildEventPayload(
        String clusterId,
        String nodeId,
        String clientId,
        String clientIp,
        String username,
        String connectionType,
        String serviceNodeIp,
        int keepAliveSeconds,
        String eventType
    ) {
        String payload = "{\"event\":\"" + safeJson(eventType)
            + "\",\"clusterId\":\"" + safeJson(clusterId)
            + "\",\"nodeId\":\"" + safeJson(nodeId)
            + "\",\"clientId\":\"" + safeJson(clientId)
            + "\",\"clientIp\":\"" + safeJson(clientIp)
            + "\",\"username\":\"" + safeJson(username)
            + "\",\"connectionType\":\"" + safeJson(connectionType)
            + "\",\"serviceNodeIp\":\"" + safeJson(serviceNodeIp)
            + "\",\"keepAliveSeconds\":" + keepAliveSeconds
            + ",\"timestamp\":" + System.currentTimeMillis()
            + "}";
        return payload.getBytes(StandardCharsets.UTF_8);
    }

    private static String safeJson(String value) {
        if (value == null) {
            return "";
        }
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"");
    }

    private static String resolveDefaultHostIp() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception ignored) {
            return "unknown";
        }
    }

    @FunctionalInterface
    public interface LifecycleEventSink {
        void publish(String topic, byte[] payload, int qos);
    }
}
