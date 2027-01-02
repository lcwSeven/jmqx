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
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.will.WillMessageStore;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A subscriber whose socket buffer is full: QoS 0 is dropped, QoS 1 waits in the session queue and is
 * sent once the buffer drained (writability-changed notification).
 */
class MqttBrokerMessageHandlerBackpressureTest {

    @Test
    void shouldDropQos0AndQueueQos1ForASlowConsumerUntilItsBufferDrains() {
        MqttBrokerMessageHandler handler = newHandler();
        EmbeddedChannel slow = newChannel(handler);
        handler.onMessage(slow.pipeline().firstContext(), connect("slow"));
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED,
            ((MqttConnAckMessage) slow.readOutbound()).variableHeader().connectReturnCode());
        handler.onMessage(slow.pipeline().firstContext(), MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription(MqttQoS.AT_LEAST_ONCE, "factory/#")
            .build());
        assertEquals(MqttMessageType.SUBACK, ((MqttMessage) slow.readOutbound()).fixedHeader().messageType());

        // Fill the pending write buffer above the high watermark without flushing: the channel is not writable.
        slow.config().setWriteBufferWaterMark(new WriteBufferWaterMark(8, 16));
        slow.unsafe().write(Unpooled.buffer(64).writeZero(64), slow.newPromise());
        assertFalse(slow.isWritable());

        EmbeddedChannel publisher = newChannel(handler);
        handler.onMessage(publisher.pipeline().firstContext(), connect("publisher"));
        publisher.readOutbound();

        publish(handler, publisher, "factory/q0", MqttQoS.AT_MOST_ONCE);
        assertNull(slow.readOutbound(), "QoS 0 must not be written to a subscriber whose buffer is full");

        publish(handler, publisher, "factory/q1", MqttQoS.AT_LEAST_ONCE);
        assertEquals(MqttMessageType.PUBACK, ((MqttMessage) publisher.readOutbound()).fixedHeader().messageType());
        assertNull(slow.readOutbound(), "QoS 1 must wait in the session queue instead of growing the buffer");

        // The socket drains: the queued message is delivered, the dropped QoS 0 message is not.
        slow.flush();
        slow.runPendingTasks();
        ByteBuf drained = slow.readOutbound();
        assertTrue(drained instanceof ByteBuf, "expected the pending buffer to be flushed first");
        drained.release();
        MqttPublishMessage delivered = (MqttPublishMessage) slow.readOutbound();
        assertEquals("factory/q1", delivered.variableHeader().topicName());
        assertEquals(MqttQoS.AT_LEAST_ONCE, delivered.fixedHeader().qosLevel());
        assertNull(slow.readOutbound());

        // Writable again: later messages go straight out.
        publish(handler, publisher, "factory/q0-again", MqttQoS.AT_MOST_ONCE);
        assertEquals("factory/q0-again",
            ((MqttPublishMessage) slow.readOutbound()).variableHeader().topicName());
        slow.close();
        publisher.close();
    }

    private static void publish(MqttBrokerMessageHandler handler, EmbeddedChannel channel, String topic, MqttQoS qos) {
        handler.onMessage(channel.pipeline().firstContext(), MqttMessageBuilders.publish()
            .messageId(1)
            .topicName(topic)
            .qos(qos)
            .payload(Unpooled.copiedBuffer("x", StandardCharsets.UTF_8))
            .build());
    }

    private static MqttMessage connect(String clientId) {
        return MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_5)
            .clientId(clientId)
            .cleanSession(true)
            .keepAlive(60)
            .build();
    }

    /** Mirrors {@code NettyMqttChannelHandler}: forwards disconnect and writability notifications. */
    private static EmbeddedChannel newChannel(MqttBrokerMessageHandler handler) {
        return new EmbeddedChannel(new SimpleChannelInboundHandler<MqttMessage>() {
            @Override
            protected void channelRead0(ChannelHandlerContext ctx, MqttMessage msg) {
                handler.onMessage(ctx, msg);
            }

            @Override
            public void channelInactive(ChannelHandlerContext ctx) {
                handler.onDisconnect(ctx.channel());
            }

            @Override
            public void channelWritabilityChanged(ChannelHandlerContext ctx) {
                handler.onWritabilityChanged(ctx.channel());
            }
        });
    }

    private static MqttBrokerMessageHandler newHandler() {
        ClientAuthenticator authenticator = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }
        };
        return new MqttBrokerMessageHandler(
            new LocalSessionRegistry(),
            new LocalSubscriptionRegistry(),
            NOOP_RETAINED_STORE,
            authenticator,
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
