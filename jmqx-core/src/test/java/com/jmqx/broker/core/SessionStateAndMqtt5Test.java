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
import com.jmqx.broker.protocol.TopicAliasTable;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.session.OfflineMessageQueue;
import com.jmqx.session.QueuedPublish;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.retained.RetainedStoreMetrics;
import com.jmqx.store.will.WillMessageStore;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttFixedHeader;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttReasonCodeAndPropertiesVariableHeader;
import io.netty.handler.codec.mqtt.MqttSubscriptionOption;
import io.netty.handler.codec.mqtt.MqttVersion;
import io.netty.handler.timeout.IdleStateHandler;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionStateAndMqtt5Test {

    @Test
    void shouldBindResolveAndValidateTopicAlias() throws Exception {
        TopicAliasTable table = new TopicAliasTable(4);
        assertEquals("a/b/c", table.bindOrResolve(1, "a/b/c"));
        assertEquals("a/b/c", table.bindOrResolve(1, ""));

        TopicAliasTable.TopicAliasException outOfRange = assertThrows(
            TopicAliasTable.TopicAliasException.class,
            () -> table.bindOrResolve(5, "x/y")
        );
        assertEquals(TopicAliasTable.REASON_TOPIC_ALIAS_INVALID, outOfRange.reasonCode());

        TopicAliasTable.TopicAliasException unbound = assertThrows(
            TopicAliasTable.TopicAliasException.class,
            () -> table.bindOrResolve(2, "")
        );
        assertEquals(TopicAliasTable.REASON_PROTOCOL_ERROR, unbound.reasonCode());
    }

    @Test
    void shouldSupportBoundedOfflineQueueAndSkipExpiredEntries() {
        OfflineMessageQueue queue = new OfflineMessageQueue(2, OfflineMessageQueue.OverflowPolicy.DROP_OLDEST);
        long now = System.currentTimeMillis();
        queue.enqueue(new QueuedPublish("t/1", new byte[]{1}, 1, false, now - 10, MqttProperties.NO_PROPERTIES));
        queue.enqueue(new QueuedPublish("t/2", new byte[]{2}, 1, false, now + 60_000, MqttProperties.NO_PROPERTIES));
        queue.enqueue(new QueuedPublish("t/3", new byte[]{3}, 1, false, now + 60_000, MqttProperties.NO_PROPERTIES));
        queue.enqueue(new QueuedPublish("t/4", new byte[]{4}, 1, false, now + 60_000, MqttProperties.NO_PROPERTIES));

        assertEquals("t/3", queue.pollValid(now).topic());
        assertEquals("t/4", queue.pollValid(now).topic());
        assertNull(queue.pollValid(now));
    }

    @Test
    void shouldSupportMqtt5AssignedClientIdKeepAliveSubscriptionOptionsPropertyForwardingAndDisconnectWill() {
        InMemoryRetainedStore retainedStore = new InMemoryRetainedStore();
        retainedStore.saveOrRemove(new RetainedMessage("env/temp", "20".getBytes(StandardCharsets.UTF_8), 1, true, 0L));

        MqttBrokerMessageHandler handler = newHandler(retainedStore);
        EmbeddedChannel chSub = newChannel();
        chSub.pipeline().addFirst("idle-state", new IdleStateHandler(120, 0, 0));
        EmbeddedChannel chPub = newChannel();
        try {
            // 1. Server-Assigned ClientId + dynamic KeepAlive
            MqttProperties connectProps = new MqttProperties();
            connectProps.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value(), 60));
            connectProps.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.RECEIVE_MAXIMUM.value(), 1));
            MqttConnectMessage emptyIdConnect = MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId("")
                .cleanSession(true)
                .keepAlive(10)
                .properties(connectProps)
                .build();
            handler.onMessage(chSub.pipeline().firstContext(), emptyIdConnect);
            MqttConnAckMessage connAck = chSub.readOutbound();
            assertNotNull(connAck);
            MqttProperties.MqttProperty<?> assignedProp = connAck.variableHeader().properties()
                .getProperty(MqttProperties.MqttPropertyType.ASSIGNED_CLIENT_IDENTIFIER.value());
            assertNotNull(assignedProp);
            String subClientId = (String) assignedProp.value();
            assertTrue(subClientId.startsWith("jmqx-"));

            // KeepAlive 10s -> 15s reader idle
            IdleStateHandler idleHandler = (IdleStateHandler) chSub.pipeline().get("idle-state");
            assertEquals(15_000L, idleHandler.getReaderIdleTimeInMillis());

            // 2. Subscribe with RetainHandling=SEND_ON_SUBSCRIBE_IF_NOT_EXISTS(1), NoLocal=true, RAP=true, SubId=77
            MqttProperties subProps = new MqttProperties();
            subProps.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER.value(), 77));
            MqttSubscriptionOption opt = new MqttSubscriptionOption(
                MqttQoS.AT_LEAST_ONCE,
                true,
                true,
                MqttSubscriptionOption.RetainedHandlingPolicy.SEND_AT_SUBSCRIBE_IF_NOT_YET_EXISTS
            );
            handler.onMessage(chSub.pipeline().firstContext(), MqttMessageBuilders.subscribe()
                .messageId(1)
                .properties(subProps)
                .addSubscription("env/temp", opt)
                .build());
            assertEquals(MqttMessageType.SUBACK, ((MqttMessage) chSub.readOutbound()).fixedHeader().messageType());
            MqttPublishMessage replayed = chSub.readOutbound();
            assertNotNull(replayed);
            assertEquals("env/temp", replayed.variableHeader().topicName());
            // MQTT-3.8.3-4: min(retained QoS 1, granted QoS 1), RETAIN set. Being QoS 1 it occupies the
            // Receive Maximum window of 1 until acknowledged.
            assertEquals(MqttQoS.AT_LEAST_ONCE, replayed.fixedHeader().qosLevel());
            assertTrue(replayed.fixedHeader().isRetain());
            handler.onMessage(chSub.pipeline().firstContext(), MqttMessageBuilders.pubAck()
                .packetId(replayed.variableHeader().packetId()).build());

            // 3. Re-subscribe with RetainHandling=SEND_AT_SUBSCRIBE_IF_NOT_EXISTS should NOT replay retained again
            handler.onMessage(chSub.pipeline().firstContext(), MqttMessageBuilders.subscribe()
                .messageId(2)
                .properties(subProps)
                .addSubscription("env/temp", opt)
                .build());
            assertEquals(MqttMessageType.SUBACK, ((MqttMessage) chSub.readOutbound()).fixedHeader().messageType());
            assertNull(chSub.readOutbound());

            // 4. Publisher connects with Will + sends MQTT 5.0 PUBLISH with UserProperty & ResponseTopic
            MqttConnectMessage pubConnect = MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId("pub-1")
                .cleanSession(true)
                .willFlag(true)
                .willTopic("env/temp")
                .willMessage("will-down".getBytes(StandardCharsets.UTF_8))
                .willQoS(MqttQoS.AT_MOST_ONCE)
                .willRetain(false)
                .build();
            handler.onMessage(chPub.pipeline().firstContext(), pubConnect);
            assertNotNull(chPub.readOutbound());

            MqttProperties pubProps = new MqttProperties();
            pubProps.add(new MqttProperties.UserProperty("traceId", "t-123"));
            pubProps.add(new MqttProperties.StringProperty(MqttProperties.MqttPropertyType.RESPONSE_TOPIC.value(), "reply/1"));
            pubProps.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL.value(), 30));

            handler.onMessage(chPub.pipeline().firstContext(), MqttMessageBuilders.publish()
                .topicName("env/temp")
                .qos(MqttQoS.AT_LEAST_ONCE)
                .retained(true)
                .messageId(10)
                .properties(pubProps)
                .payload(Unpooled.copiedBuffer("25", StandardCharsets.UTF_8))
                .build());
            assertEquals(MqttMessageType.PUBACK, ((MqttMessage) chPub.readOutbound()).fixedHeader().messageType());

            MqttPublishMessage delivered1 = chSub.readOutbound();
            assertNotNull(delivered1);
            assertTrue(delivered1.fixedHeader().isRetain());
            assertEquals(77, delivered1.variableHeader().properties()
                .getProperty(MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER.value()).value());
            assertEquals("reply/1", delivered1.variableHeader().properties()
                .getProperty(MqttProperties.MqttPropertyType.RESPONSE_TOPIC.value()).value());

            // 5. Second QoS1 message hits Receive Maximum=1 and is queued until PUBACK
            handler.onMessage(chPub.pipeline().firstContext(), MqttMessageBuilders.publish()
                .topicName("env/temp")
                .qos(MqttQoS.AT_LEAST_ONCE)
                .messageId(11)
                .payload(Unpooled.copiedBuffer("26", StandardCharsets.UTF_8))
                .build());
            assertEquals(MqttMessageType.PUBACK, ((MqttMessage) chPub.readOutbound()).fixedHeader().messageType());
            assertNull(chSub.readOutbound());

            // PUBACK frees slot -> drains queued message
            handler.onMessage(chSub.pipeline().firstContext(), MqttMessageBuilders.pubAck()
                .packetId(delivered1.variableHeader().packetId())
                .build());
            chSub.runPendingTasks();
            MqttPublishMessage delivered2 = chSub.readOutbound();
            assertNotNull(delivered2);
            assertEquals("26", delivered2.payload().toString(StandardCharsets.UTF_8));

            // 6. DISCONNECT with reason code 0x04 triggers Will publication
            MqttMessage disconnectWithWill = new MqttMessage(
                new MqttFixedHeader(MqttMessageType.DISCONNECT, false, MqttQoS.AT_MOST_ONCE, false, 0),
                new MqttReasonCodeAndPropertiesVariableHeader((byte) 0x04, MqttProperties.NO_PROPERTIES)
            );
            handler.onMessage(chPub.pipeline().firstContext(), disconnectWithWill);
            handler.onDisconnect(chPub);
            MqttPublishMessage willDelivered = chSub.readOutbound();
            assertNotNull(willDelivered);
            assertEquals("will-down", willDelivered.payload().toString(StandardCharsets.UTF_8));

            // 7. NoLocal prevents self-delivery
            handler.onMessage(chSub.pipeline().firstContext(), MqttMessageBuilders.publish()
                .topicName("env/temp")
                .qos(MqttQoS.AT_MOST_ONCE)
                .payload(Unpooled.copiedBuffer("self", StandardCharsets.UTF_8))
                .build());
            assertNull(chSub.readOutbound());

            // 8. Persistent offline session retains queued message until reconnect
            chSub.close();
            handler.onDisconnect(chSub);
            assertFalse(chSub.isOpen());
            handler.publishSystemTopic("env/temp", "offline-msg".getBytes(StandardCharsets.UTF_8));

            EmbeddedChannel chSubReconnect = newChannel();
            try {
                handler.onMessage(chSubReconnect.pipeline().firstContext(), MqttMessageBuilders.connect()
                    .protocolVersion(MqttVersion.MQTT_5)
                    .clientId(subClientId)
                    .cleanSession(false)
                    .keepAlive(10)
                    .properties(connectProps)
                    .build());
                MqttConnAckMessage reConnAck = chSubReconnect.readOutbound();
                assertNotNull(reConnAck);
                assertTrue(reConnAck.variableHeader().isSessionPresent());
                MqttPublishMessage drained = chSubReconnect.readOutbound();
                assertNotNull(drained);
                assertEquals("offline-msg", drained.payload().toString(StandardCharsets.UTF_8));
            } finally {
                chSubReconnect.finishAndReleaseAll();
            }
        } finally {
            handler.shutdown();
            chSub.finishAndReleaseAll();
            chPub.finishAndReleaseAll();
        }
    }

    @Test
    void shouldDelayWillPublicationAndIgnoreStaleChannelDisconnect() throws Exception {
        InMemoryRetainedStore retainedStore = new InMemoryRetainedStore();
        MqttBrokerMessageHandler handler = newHandler(retainedStore);
        EmbeddedChannel sub = newChannel();
        EmbeddedChannel pub1 = newChannel();
        EmbeddedChannel pub2 = newChannel();
        try {
            // Subscriber joins
            handler.onMessage(sub.pipeline().firstContext(), MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId("sub-will")
                .cleanSession(true)
                .build());
            assertNotNull(sub.readOutbound());
            handler.onMessage(sub.pipeline().firstContext(), MqttMessageBuilders.subscribe()
                .messageId(1)
                .addSubscription(MqttQoS.AT_MOST_ONCE, "status/pub")
                .build());
            assertNotNull(sub.readOutbound());

            // Publisher connects with Will Delay=1s and Session Expiry=10s
            MqttProperties connectProps = new MqttProperties();
            connectProps.add(new MqttProperties.IntegerProperty(
                MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value(), 10));
            MqttProperties willProps = new MqttProperties();
            willProps.add(new MqttProperties.IntegerProperty(
                MqttProperties.MqttPropertyType.WILL_DELAY_INTERVAL.value(), 1));
            handler.onMessage(pub1.pipeline().firstContext(), MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId("pub-will")
                .cleanSession(false)
                .properties(connectProps)
                .willFlag(true)
                .willTopic("status/pub")
                .willMessage("delayed-offline".getBytes(StandardCharsets.UTF_8))
                .willQoS(MqttQoS.AT_MOST_ONCE)
                .willProperties(willProps)
                .build());
            assertNotNull(pub1.readOutbound());

            // Takeover with pub2 -> stale pub1 disconnect must NOT evict pub2 or fire Will
            handler.onMessage(pub2.pipeline().firstContext(), MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId("pub-will")
                .cleanSession(false)
                .properties(connectProps)
                .willFlag(true)
                .willTopic("status/pub")
                .willMessage("delayed-offline".getBytes(StandardCharsets.UTF_8))
                .willQoS(MqttQoS.AT_MOST_ONCE)
                .willProperties(willProps)
                .build());
            assertNotNull(pub2.readOutbound());
            handler.onDisconnect(pub1);
            assertNull(sub.readOutbound());

            // Verify pub2 is still registered and able to publish
            handler.onMessage(pub2.pipeline().firstContext(), MqttMessageBuilders.publish()
                .topicName("status/pub")
                .qos(MqttQoS.AT_MOST_ONCE)
                .payload(Unpooled.copiedBuffer("alive", StandardCharsets.UTF_8))
                .build());
            MqttPublishMessage alive = sub.readOutbound();
            assertNotNull(alive);
            assertEquals("alive", alive.payload().toString(StandardCharsets.UTF_8));

            // Ungraceful disconnect of pub2 should NOT publish Will immediately, then fire after ~1s
            pub2.close();
            handler.onDisconnect(pub2);
            assertNull(sub.readOutbound());

            long deadline = System.currentTimeMillis() + 2500L;
            MqttPublishMessage willMsg = null;
            while (System.currentTimeMillis() < deadline && willMsg == null) {
                Thread.sleep(50L);
                willMsg = sub.readOutbound();
            }
            assertNotNull(willMsg);
            assertEquals("delayed-offline", willMsg.payload().toString(StandardCharsets.UTF_8));
        } finally {
            handler.shutdown();
            sub.finishAndReleaseAll();
            pub1.finishAndReleaseAll();
            pub2.finishAndReleaseAll();
        }
    }

    private static EmbeddedChannel newChannel() {
        return new EmbeddedChannel(new ChannelInboundHandlerAdapter());
    }

    private static MqttBrokerMessageHandler newHandler(RetainedMessageStore retainedStore) {
        ClientAuthenticator allowAllAuth = new ClientAuthenticator() {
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
            retainedStore,
            allowAllAuth,
            ClientBlacklist.NOOP,
            new AllowAllAclAuthorizer(),
            new SharedSubscriptionManager(),
            null,
            false,
            true,
            Qos1InflightStore.NOOP,
            Qos2InflightStore.NOOP,
            WillMessageStore.NOOP,
            1024 * 1024,
            new DefaultGlobalSubscriptionRegistry(),
            "node-1",
            command -> 1L,
            (topic, payload, qos, targetPlans) -> {
            },
            AdminReporter.NOOP,
            "default",
            "",
            2,
            false,
            1000,
            new BrokerRateLimitConfig(false, 0, false, 0, "", false, 0, 0, "", 60, 300)
        );
    }

    private static final class InMemoryRetainedStore implements RetainedMessageStore {
        private final Map<String, RetainedMessage> store = new ConcurrentHashMap<>();

        @Override
        public void saveOrRemove(RetainedMessage message) {
            if (message.payload() == null || message.payload().length == 0) {
                store.remove(message.topic());
            } else {
                store.put(message.topic(), message);
            }
        }

        @Override
        public List<RetainedMessage> findByTopicFilter(String topicFilter) {
            List<RetainedMessage> out = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (RetainedMessage msg : store.values()) {
                if (!msg.isExpired(now) && com.jmqx.common.TopicMatcher.matches(topicFilter, msg.topic())) {
                    out.add(msg);
                }
            }
            return out;
        }

        @Override
        public RetainedStoreMetrics metrics() {
            return new RetainedStoreMetrics(store.size(), 0, 0, 0, 0, 0);
        }

        @Override
        public void close() {
            store.clear();
        }
    }
}
