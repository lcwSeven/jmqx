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
import com.jmqx.acl.AllowAllAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.bridge.MessageBridge;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.will.WillMessageStore;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageIdVariableHeader;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttSubAckMessage;
import io.netty.handler.codec.mqtt.MqttSubscribeMessage;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MqttBrokerMessageHandlerHotPathTest {

    @Test
    void shouldCompleteFastPathConnectSubscribePublishWithoutBlockingOnMetadataGateway() throws Exception {
        CountDownLatch metadataRelease = new CountDownLatch(1);
        CountDownLatch firstMetadataEntered = new CountDownLatch(1);
        List<MetadataCommand> metadataCommands = new CopyOnWriteArrayList<>();

        MetadataCommandGateway blockingGateway = command -> {
            metadataCommands.add(command);
            firstMetadataEntered.countDown();
            try {
                metadataRelease.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return -1L;
            }
            return metadataCommands.size();
        };

        AtomicInteger asyncAuthCalls = new AtomicInteger();
        ClientAuthenticator fastAuthenticator = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                asyncAuthCalls.incrementAndGet();
                return AuthResult.allow();
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow();
            }
        };

        MqttBrokerMessageHandler handler = newHandler(fastAuthenticator, new AllowAllAclAuthorizer(), blockingGateway);
        EmbeddedChannel subscriber = newChannel(handler);
        EmbeddedChannel publisher = newChannel(handler);
        try {
            // CONNECT should complete synchronously on the fast path even though MetadataCommandGateway blocks.
            subscriber.writeInbound(connectPacket("sub-1"));
            MqttConnAckMessage subConnAck = subscriber.readOutbound();
            assertNotNull(subConnAck);
            assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, subConnAck.variableHeader().connectReturnCode());

            publisher.writeInbound(connectPacket("pub-1"));
            MqttConnAckMessage pubConnAck = publisher.readOutbound();
            assertNotNull(pubConnAck);
            assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, pubConnAck.variableHeader().connectReturnCode());
            assertEquals(0, asyncAuthCalls.get());

            // SUBSCRIBE should complete synchronously on the fast path.
            subscriber.writeInbound(subscribePacket(10, "telemetry/temp", MqttQoS.AT_LEAST_ONCE));
            MqttSubAckMessage subAck = subscriber.readOutbound();
            assertNotNull(subAck);
            assertEquals(List.of(MqttQoS.AT_LEAST_ONCE.value()), subAck.payload().grantedQoSLevels());

            // Retained QoS1 PUBLISH should deliver and PUBACK synchronously without waiting for Raft/metadata.
            publisher.writeInbound(publishPacket(20, "telemetry/temp", "42", MqttQoS.AT_LEAST_ONCE, true));
            MqttMessage pubAck = publisher.readOutbound();
            assertNotNull(pubAck);
            assertEquals(MqttMessageType.PUBACK, pubAck.fixedHeader().messageType());
            assertEquals(20, ((MqttMessageIdVariableHeader) pubAck.variableHeader()).messageId());

            MqttPublishMessage delivered = subscriber.readOutbound();
            assertNotNull(delivered);
            assertEquals("telemetry/temp", delivered.variableHeader().topicName());
            assertEquals("42", delivered.payload().toString(StandardCharsets.UTF_8));
            delivered.release();

            // Disconnect should also return immediately without blocking on metadata gateway.
            subscriber.close();

            // Background metadata submitter receives the queued commands once released.
            assertTrue(firstMetadataEntered.await(3, TimeUnit.SECONDS));
            metadataRelease.countDown();
            waitUntil(() -> metadataCommands.stream().anyMatch(cmd ->
                "retained.message".equals(cmd.namespace()) && "telemetry/temp".equals(cmd.key())), 3_000L);
            waitUntil(() -> metadataCommands.stream().anyMatch(cmd ->
                "route.subscription".equals(cmd.namespace()) && "telemetry/temp".equals(cmd.key())), 3_000L);
            waitUntil(() -> metadataCommands.stream().anyMatch(cmd ->
                "session.client".equals(cmd.namespace()) && "online".equals(cmd.operation())), 3_000L);
            waitUntil(() -> metadataCommands.stream().anyMatch(cmd ->
                "session.client".equals(cmd.namespace()) && "auth_cache_evict".equals(cmd.operation())), 3_000L);
        } finally {
            metadataRelease.countDown();
            subscriber.close();
            publisher.close();
            handler.shutdown();
        }
    }

    @Test
    void shouldPreservePerChannelPublishOrderWhenSlowAclIsFollowedByFastAcl() throws Exception {
        CompletableFuture<AclDecision> slowPublishFuture = new CompletableFuture<>();
        AclAuthorizer mixedAcl = new AclAuthorizer() {
            @Override
            public AclDecision authorize(AclRequest request) {
                return AclDecision.ALLOW;
            }

            @Override
            public AclDecision tryAuthorizeFast(AclRequest request) {
                if (request.getAction() == AclAction.PUBLISH && "topic/slow".equals(request.getTopic())) {
                    return null;
                }
                return AclDecision.ALLOW;
            }

            @Override
            public CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
                if (request.getAction() == AclAction.PUBLISH && "topic/slow".equals(request.getTopic())) {
                    return slowPublishFuture;
                }
                return CompletableFuture.completedFuture(AclDecision.ALLOW);
            }
        };

        ClientAuthenticator fastAuth = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow();
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow();
            }
        };

        MqttBrokerMessageHandler handler = newHandler(fastAuth, mixedAcl, command -> 1L);
        EmbeddedChannel subscriber = newChannel(handler);
        EmbeddedChannel publisher = newChannel(handler);
        try {
            subscriber.writeInbound(connectPacket("sub-order"));
            subscriber.readOutbound();
            subscriber.writeInbound(subscribePacket(1, "topic/+", MqttQoS.AT_MOST_ONCE));
            subscriber.readOutbound();

            publisher.writeInbound(connectPacket("pub-order"));
            publisher.readOutbound();

            // Send slow-ACL publish first, then fast-ACL publish immediately on the same channel.
            publisher.writeInbound(publishPacket(0, "topic/slow", "first", MqttQoS.AT_MOST_ONCE, false));
            publisher.writeInbound(publishPacket(0, "topic/fast", "second", MqttQoS.AT_MOST_ONCE, false));

            // Fast publish must NOT overtake slow publish while slow publish is still pending.
            publisher.runPendingTasks();
            assertNull(subscriber.readOutbound());

            // Release slow publish ACL -> both must be delivered strictly in FIFO order.
            slowPublishFuture.complete(AclDecision.ALLOW);
            waitUntil(() -> {
                publisher.runPendingTasks();
                return subscriber.outboundMessages().size() >= 2;
            }, 3_000L);

            MqttPublishMessage first = subscriber.readOutbound();
            MqttPublishMessage second = subscriber.readOutbound();
            assertNotNull(first);
            assertNotNull(second);
            assertEquals("topic/slow", first.variableHeader().topicName());
            assertEquals("first", first.payload().toString(StandardCharsets.UTF_8));
            assertEquals("topic/fast", second.variableHeader().topicName());
            assertEquals("second", second.payload().toString(StandardCharsets.UTF_8));
            first.release();
            second.release();

            // Once sequencer returns to idle, subsequent fast publishes run synchronously again.
            publisher.writeInbound(publishPacket(0, "topic/fast", "third", MqttQoS.AT_MOST_ONCE, false));
            MqttPublishMessage third = subscriber.readOutbound();
            assertNotNull(third);
            assertEquals("third", third.payload().toString(StandardCharsets.UTF_8));
            third.release();
        } finally {
            slowPublishFuture.complete(AclDecision.ALLOW);
            subscriber.close();
            publisher.close();
            handler.shutdown();
        }
    }

    @Test
    void shouldOffloadSlowSubscribeAclOffEventLoop() throws Exception {
        CompletableFuture<AclDecision> slowSubscribeFuture = new CompletableFuture<>();
        AclAuthorizer slowSubscribeAcl = new AclAuthorizer() {
            @Override
            public AclDecision authorize(AclRequest request) {
                return AclDecision.ALLOW;
            }

            @Override
            public AclDecision tryAuthorizeFast(AclRequest request) {
                return null;
            }

            @Override
            public CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
                return slowSubscribeFuture;
            }
        };

        ClientAuthenticator fastAuth = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow();
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow();
            }
        };

        MqttBrokerMessageHandler handler = newHandler(fastAuth, slowSubscribeAcl, command -> 1L);
        EmbeddedChannel channel = newChannel(handler);
        try {
            channel.writeInbound(connectPacket("sub-async"));
            channel.readOutbound();

            channel.writeInbound(subscribePacket(99, "async/topic", MqttQoS.AT_LEAST_ONCE));
            assertNull(channel.readOutbound());

            slowSubscribeFuture.complete(AclDecision.ALLOW);
            waitUntil(() -> {
                channel.runPendingTasks();
                return !channel.outboundMessages().isEmpty();
            }, 3_000L);

            MqttSubAckMessage subAck = channel.readOutbound();
            assertNotNull(subAck);
            assertEquals(99, subAck.variableHeader().messageId());
            assertEquals(List.of(MqttQoS.AT_LEAST_ONCE.value()), subAck.payload().grantedQoSLevels());
        } finally {
            slowSubscribeFuture.complete(AclDecision.DENY);
            channel.close();
            handler.shutdown();
        }
    }

    private static MqttBrokerMessageHandler newHandler(
        ClientAuthenticator authenticator,
        AclAuthorizer aclAuthorizer,
        MetadataCommandGateway gateway
    ) {
        return new MqttBrokerMessageHandler(
            new LocalSessionRegistry(),
            new LocalSubscriptionRegistry(),
            NOOP_RETAINED_STORE,
            authenticator,
            ClientBlacklist.NOOP,
            aclAuthorizer,
            new SharedSubscriptionManager(),
            MessageBridge.NOOP,
            false,
            true,
            Qos1InflightStore.NOOP,
            Qos2InflightStore.NOOP,
            WillMessageStore.NOOP,
            1024 * 1024,
            new DefaultGlobalSubscriptionRegistry(),
            "node-1",
            gateway,
            (topic, payload, publishQos, targetPlans) -> {
            },
            AdminReporter.NOOP,
            "default",
            "",
            2,
            true,
            1000,
            BrokerRateLimitConfig.of(false, 0, false, 0, "fixed_window", false, 0, 0, "fixed_window", 60, 300)
        );
    }

    private static EmbeddedChannel newChannel(MqttBrokerMessageHandler handler) {
        return new EmbeddedChannel(new SimpleChannelInboundHandler<MqttMessage>() {
            @Override
            protected void channelRead0(ChannelHandlerContext ctx, MqttMessage msg) {
                handler.onMessage(ctx, msg);
            }

            @Override
            public void channelInactive(ChannelHandlerContext ctx) throws Exception {
                handler.onDisconnect(ctx.channel());
                super.channelInactive(ctx);
            }
        });
    }

    private static MqttConnectMessage connectPacket(String clientId) {
        return MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_3_1_1)
            .clientId(clientId)
            .cleanSession(true)
            .keepAlive(60)
            .build();
    }

    private static MqttSubscribeMessage subscribePacket(int messageId, String topicFilter, MqttQoS qos) {
        return MqttMessageBuilders.subscribe()
            .messageId(messageId)
            .addSubscription(qos, topicFilter)
            .build();
    }

    private static MqttPublishMessage publishPacket(int messageId, String topic, String payload, MqttQoS qos, boolean retained) {
        MqttMessageBuilders.PublishBuilder builder = MqttMessageBuilders.publish()
            .topicName(topic)
            .qos(qos)
            .retained(retained)
            .payload(Unpooled.copiedBuffer(payload, StandardCharsets.UTF_8));
        if (qos != MqttQoS.AT_MOST_ONCE) {
            builder.messageId(messageId);
        }
        return builder.build();
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10L);
        }
        assertTrue(condition.getAsBoolean(), "condition was not satisfied within timeout");
    }

    private static final RetainedMessageStore NOOP_RETAINED_STORE = new RetainedMessageStore() {
        @Override
        public void saveOrRemove(RetainedMessage message) {
        }

        @Override
        public List<RetainedMessage> findByTopicFilter(String topicFilter) {
            return Collections.emptyList();
        }
    };
}
