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
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A client id taken over by a new connection while the previous connection's cleanup is still running
 * on another thread: the cleanup must not remove the new session or tear down its state.
 */
class MqttBrokerMessageHandlerSessionTakeoverTest {

    @Test
    void shouldKeepTheTakeoverSessionWhenTheOldCleanupFinishesLate() throws Exception {
        BlockingAuthenticator authenticator = new BlockingAuthenticator().arm();
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        LocalSubscriptionRegistry subscriptions = new LocalSubscriptionRegistry();
        MqttBrokerMessageHandler handler = newHandler(authenticator, sessions, subscriptions);
        AtomicReference<EmbeddedChannel> takeoverChannel = new AtomicReference<>();

        // The previous connection: its disconnect cleanup gets as far as the auth-cache eviction and
        // then stalls there, i.e. it has already passed the "is my session still current?" check.
        EmbeddedChannel oldChannel = newChannel(handler, false);
        handler.onMessage(oldChannel.pipeline().firstContext(), connect("dup"));
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED,
            ((MqttConnAckMessage) oldChannel.readOutbound()).variableHeader().connectReturnCode());
        Thread oldCleanup = new Thread(() -> handler.onDisconnect(oldChannel), "old-cleanup");
        oldCleanup.start();
        assertTrue(authenticator.evictEntered.await(5, TimeUnit.SECONDS), "cleanup did not reach the eviction");

        // Takeover by a new connection for the same client id, which subscribes once connected.
        Thread takeover = new Thread(() -> {
            EmbeddedChannel channel = newChannel(handler, false);
            takeoverChannel.set(channel);
            handler.onMessage(channel.pipeline().firstContext(), connect("dup"));
            channel.readOutbound();
            handler.onMessage(channel.pipeline().firstContext(), MqttMessageBuilders.subscribe()
                .messageId(1)
                .addSubscription(MqttQoS.AT_MOST_ONCE, "factory/#")
                .build());
            channel.readOutbound();
        }, "takeover");
        takeover.start();
        awaitBlockedOrFinished(takeover);

        authenticator.release.countDown();
        oldCleanup.join(TimeUnit.SECONDS.toMillis(5));
        takeover.join(TimeUnit.SECONDS.toMillis(5));
        assertTrue(!oldCleanup.isAlive() && !takeover.isAlive(), "threads did not finish");

        // The new session owns the client id and still receives what it subscribed to.
        EmbeddedChannel channel = takeoverChannel.get();
        assertSame(channel, sessions.get("dup").orElseThrow().channel(), "takeover session was removed by the old cleanup");
        EmbeddedChannel publisher = newChannel(handler, true);
        handler.onMessage(publisher.pipeline().firstContext(), connect("publisher"));
        publisher.readOutbound();
        handler.onMessage(publisher.pipeline().firstContext(), MqttMessageBuilders.publish()
            .topicName("factory/line1")
            .qos(MqttQoS.AT_MOST_ONCE)
            .payload(Unpooled.copiedBuffer("x", StandardCharsets.UTF_8))
            .build());
        Object outbound = channel.readOutbound();
        assertTrue(outbound instanceof MqttPublishMessage, "subscription of the takeover session was torn down: " + outbound);
        assertEquals("factory/line1", ((MqttPublishMessage) outbound).variableHeader().topicName());

        // Its session state must have survived as well: when the takeover connection ends, its
        // subscriptions are released (a session whose state was wiped by the stale cleanup leaks them).
        handler.onDisconnect(channel);
        assertTrue(subscriptions.topicFilters().isEmpty(), "subscriptions of the ended takeover session were not released: "
            + subscriptions.topicFilters());
    }

    @Test
    void shouldIgnoreTheDisconnectOfAConnectionSupersededEarlier() {
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        MqttBrokerMessageHandler handler = newHandler(new BlockingAuthenticator(), sessions, new LocalSubscriptionRegistry());

        EmbeddedChannel oldChannel = newChannel(handler, false);
        handler.onMessage(oldChannel.pipeline().firstContext(), connect("dup"));
        oldChannel.readOutbound();

        // The takeover happens first; the old connection reports its disconnect only afterwards.
        EmbeddedChannel newChannel = newChannel(handler, true);
        handler.onMessage(newChannel.pipeline().firstContext(), connect("dup"));
        newChannel.readOutbound();
        assertEquals(MqttMessageType.SUBACK, ((MqttMessage) subscribe(handler, newChannel)).fixedHeader().messageType());
        handler.onDisconnect(oldChannel);

        assertSame(newChannel, sessions.get("dup").orElseThrow().channel(), "a stale disconnect removed the takeover session");
        EmbeddedChannel publisher = newChannel(handler, true);
        handler.onMessage(publisher.pipeline().firstContext(), connect("publisher"));
        publisher.readOutbound();
        handler.onMessage(publisher.pipeline().firstContext(), MqttMessageBuilders.publish()
            .topicName("factory/line1")
            .qos(MqttQoS.AT_MOST_ONCE)
            .payload(Unpooled.copiedBuffer("x", StandardCharsets.UTF_8))
            .build());
        Object outbound = newChannel.readOutbound();
        assertTrue(outbound instanceof MqttPublishMessage, "subscription of the takeover session was torn down: " + outbound);
        assertEquals("factory/line1", ((MqttPublishMessage) outbound).variableHeader().topicName());
    }

    private static Object subscribe(MqttBrokerMessageHandler handler, EmbeddedChannel channel) {
        handler.onMessage(channel.pipeline().firstContext(), MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription(MqttQoS.AT_MOST_ONCE, "factory/#")
            .build());
        return channel.readOutbound();
    }

    /** Waits until {@code thread} blocks on the session lock or finishes; returns once either is observed. */
    private static void awaitBlockedOrFinished(Thread thread) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (thread.isAlive() && System.nanoTime() < deadline) {
            Thread.State state = thread.getState();
            if (state == Thread.State.BLOCKED) {
                return;
            }
            Thread.sleep(5L);
        }
    }

    private static MqttConnectMessage connect(String clientId) {
        MqttProperties properties = new MqttProperties();
        return MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_5)
            .clientId(clientId)
            .cleanSession(true)
            .keepAlive(60)
            .properties(properties)
            .build();
    }

    private static EmbeddedChannel newChannel(MqttBrokerMessageHandler handler, boolean reportDisconnect) {
        return new EmbeddedChannel(new SimpleChannelInboundHandler<MqttMessage>() {
            @Override
            protected void channelRead0(ChannelHandlerContext ctx, MqttMessage msg) {
                handler.onMessage(ctx, msg);
            }

            @Override
            public void channelInactive(ChannelHandlerContext ctx) {
                if (reportDisconnect) {
                    handler.onDisconnect(ctx.channel());
                }
            }
        });
    }

    private static MqttBrokerMessageHandler newHandler(
        ClientAuthenticator authenticator,
        LocalSessionRegistry sessions,
        LocalSubscriptionRegistry subscriptions
    ) {
        return new MqttBrokerMessageHandler(
            sessions,
            subscriptions,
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

    /**
     * Lets the first test pause the disconnect cleanup inside the auth-cache eviction. The takeover in the
     * second test also runs a teardown (of the displaced connection), so blocking is armed explicitly.
     */
    private static final class BlockingAuthenticator implements ClientAuthenticator {
        private final CountDownLatch evictEntered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final java.util.concurrent.atomic.AtomicBoolean armed = new java.util.concurrent.atomic.AtomicBoolean(false);

        BlockingAuthenticator arm() {
            armed.set(true);
            return this;
        }

        @Override
        public AuthResult authenticateResult(String clientId, String username, String password) {
            return AuthResult.allow(false);
        }

        @Override
        public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
            return AuthResult.allow(false);
        }

        @Override
        public void evictCache(String clientId, String username) {
            if (!armed.get()) {
                return;
            }
            evictEntered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
