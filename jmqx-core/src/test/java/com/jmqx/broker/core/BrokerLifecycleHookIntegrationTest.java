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

import com.jmqx.acl.AllowAllAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.bridge.MessageBridge;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.spi.BrokerLifecycleHook;
import com.jmqx.spi.ClientConnectedEvent;
import com.jmqx.spi.ClientDisconnectedEvent;
import com.jmqx.spi.MessagePublishedEvent;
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
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerLifecycleHookIntegrationTest {

    @Test
    void shouldFireConnectPublishDisconnectAndCloseHooksInOrder() {
        List<ClientConnectedEvent> connected = new CopyOnWriteArrayList<>();
        List<MessagePublishedEvent> published = new CopyOnWriteArrayList<>();
        List<ClientDisconnectedEvent> disconnected = new CopyOnWriteArrayList<>();
        AtomicBoolean hookClosed = new AtomicBoolean(false);

        MqttBrokerMessageHandler handler = newHandler();
        handler.addLifecycleHook(new BrokerLifecycleHook() {
            @Override
            public String name() {
                return "recorder";
            }

            @Override
            public void onClientConnected(ClientConnectedEvent event) {
                connected.add(event);
            }

            @Override
            public void onMessagePublished(MessagePublishedEvent event) {
                if ("spi/test".equals(event.topic())) {
                    published.add(event);
                }
            }

            @Override
            public void onClientDisconnected(ClientDisconnectedEvent event) {
                disconnected.add(event);
            }

            @Override
            public void close() {
                hookClosed.set(true);
            }
        });

        EmbeddedChannel channel = newChannel(handler);
        try {
            channel.writeInbound(MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_3_1_1)
                .clientId("spi-client-1")
                .username("alice")
                .cleanSession(true)
                .keepAlive(60)
                .build());
            MqttConnAckMessage connAck = channel.readOutbound();
            assertNotNull(connAck);
            assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, connAck.variableHeader().connectReturnCode());

            channel.writeInbound(MqttMessageBuilders.publish()
                .topicName("spi/test")
                .qos(MqttQoS.AT_LEAST_ONCE)
                .messageId(1)
                .payload(Unpooled.copiedBuffer("hello-spi", StandardCharsets.UTF_8))
                .build());
            assertNotNull(channel.readOutbound());

            channel.writeInbound(MqttMessageBuilders.disconnect().build());
            channel.finishAndReleaseAll();

            assertEquals(1, connected.size());
            assertEquals("spi-client-1", connected.get(0).clientId());
            assertEquals("alice", connected.get(0).username());

            assertEquals(1, published.size());
            assertEquals("spi/test", published.get(0).topic());
            assertEquals(1, published.get(0).qos());
            assertEquals("hello-spi", new String(published.get(0).payload(), StandardCharsets.UTF_8));

            assertEquals(1, disconnected.size());
            assertEquals("spi-client-1", disconnected.get(0).clientId());
            assertTrue(disconnected.get(0).graceful());
        } finally {
            handler.shutdown();
        }
        assertTrue(hookClosed.get());
    }

    private static MqttBrokerMessageHandler newHandler() {
        ClientAuthenticator allowFast = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow();
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow();
            }
        };
        return new MqttBrokerMessageHandler(
            new LocalSessionRegistry(),
            new LocalSubscriptionRegistry(),
            new RetainedMessageStore() {
                @Override
                public void saveOrRemove(RetainedMessage message) {
                }

                @Override
                public List<RetainedMessage> findByTopicFilter(String topicFilter) {
                    return Collections.emptyList();
                }
            },
            allowFast,
            ClientBlacklist.NOOP,
            new AllowAllAclAuthorizer(),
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
            command -> 1L,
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
}
