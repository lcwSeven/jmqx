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

package com.jmqx.store.rocksdb;

import com.jmqx.acl.AllowAllAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.SubscriptionOptions;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.retained.RetainedStoreMetrics;
import com.jmqx.store.session.PersistentSessionStore;
import com.jmqx.store.will.WillMessageStore;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttSubscribeMessage;
import io.netty.handler.codec.mqtt.MqttSubscriptionOption;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RocksDbPersistentSessionStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void persistsFullMqtt5SubscriptionOptionsAndDeletesExpired() {
        String dbPath = tempDir.resolve("session-options").toString();
        long futureExpire = System.currentTimeMillis() + 60_000L;
        long pastExpire = System.currentTimeMillis() - 1_000L;

        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbPersistentSessionStore store = new RocksDbPersistentSessionStore(engine);
            store.save(new PersistentSessionStore.PersistedSession(
                    "client-1",
                    3600L,
                    futureExpire,
                    Map.of("sensors/+/temp", new SubscriptionOptions(2, true, true, 1, 42))
            ));
            store.save(new PersistentSessionStore.PersistedSession(
                    "client-expired",
                    60L,
                    pastExpire,
                    Map.of("old/#", SubscriptionOptions.qosOnly(1))
            ));
        }

        try (UnifiedRocksDbEngine reopened = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbPersistentSessionStore store = new RocksDbPersistentSessionStore(reopened);
            Optional<PersistentSessionStore.PersistedSession> loaded = store.load("client-1");
            assertTrue(loaded.isPresent());
            assertEquals(3600L, loaded.get().sessionExpiryIntervalSeconds());
            SubscriptionOptions opts = loaded.get().subscriptions().get("sensors/+/temp");
            assertNotNull(opts);
            assertEquals(2, opts.qos());
            assertTrue(opts.noLocal());
            assertTrue(opts.retainAsPublished());
            assertEquals(1, opts.retainHandling());
            assertEquals(42, opts.subscriptionId());

            assertTrue(store.load("client-expired").isEmpty());
        }
    }

    @Test
    void brokerRestoresPersistentSessionAndSubscriptionsAcrossRestart() {
        String dbPath = tempDir.resolve("session-broker-restart").toString();

        // 1. Initial broker run: client connects with cleanStart=false, subscribes, disconnects
        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbPersistentSessionStore store = new RocksDbPersistentSessionStore(engine);
            LocalSubscriptionRegistry subRegistry = new LocalSubscriptionRegistry();
            MqttBrokerMessageHandler handler = newHandler(subRegistry, store);
            EmbeddedChannel ch = new EmbeddedChannel(new ChannelInboundHandlerAdapter());

            MqttConnectMessage connect = buildMqtt5Connect("dev-persist", false, 3600);
            handler.onMessage(ch.pipeline().firstContext(), connect);
            MqttConnAckMessage connAck = ch.readOutbound();
            assertNotNull(connAck);
            assertFalse(connAck.variableHeader().isSessionPresent());

            MqttSubscribeMessage sub = MqttMessageBuilders.subscribe()
                    .messageId(1)
                    .addSubscription("devices/+/telemetry", new MqttSubscriptionOption(MqttQoS.AT_LEAST_ONCE, true, true, MqttSubscriptionOption.RetainedHandlingPolicy.SEND_AT_SUBSCRIBE_IF_NOT_YET_EXISTS))
                    .build();
            handler.onMessage(ch.pipeline().firstContext(), sub);
            assertNotNull(ch.readOutbound()); // SUBACK
            assertEquals(1, subRegistry.findSubscriptions("dev-persist").size());

            handler.onDisconnect(ch);
            ch.finishAndReleaseAll();
        }

        // 2. Simulated restart: fresh registries + reopened RocksDB
        try (UnifiedRocksDbEngine reopened = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbPersistentSessionStore store = new RocksDbPersistentSessionStore(reopened);
            LocalSubscriptionRegistry freshSubs = new LocalSubscriptionRegistry();
            MqttBrokerMessageHandler freshHandler = newHandler(freshSubs, store);

            EmbeddedChannel reconnectCh = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
            freshHandler.onMessage(reconnectCh.pipeline().firstContext(), buildMqtt5Connect("dev-persist", false, 3600));
            MqttConnAckMessage connAck = reconnectCh.readOutbound();
            assertNotNull(connAck);
            assertTrue(connAck.variableHeader().isSessionPresent());
            assertEquals(1, freshSubs.findSubscriptions("dev-persist").size());
            SubscriptionOptions restoredOpts = freshSubs.findSubscriptionOptions("dev-persist", "devices/+/telemetry");
            assertNotNull(restoredOpts);
            assertEquals(1, restoredOpts.qos());
            assertTrue(restoredOpts.noLocal());
            assertTrue(restoredOpts.retainAsPublished());
            freshHandler.onDisconnect(reconnectCh);
            reconnectCh.finishAndReleaseAll();

            // 3. Reconnect with cleanStart=true purges persisted session
            EmbeddedChannel cleanCh = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
            freshHandler.onMessage(cleanCh.pipeline().firstContext(), buildMqtt5Connect("dev-persist", true, 0));
            MqttConnAckMessage cleanAck = cleanCh.readOutbound();
            assertNotNull(cleanAck);
            assertFalse(cleanAck.variableHeader().isSessionPresent());
            assertTrue(store.load("dev-persist").isEmpty());
            freshHandler.onDisconnect(cleanCh);
            cleanCh.finishAndReleaseAll();
        }
    }

    private static MqttConnectMessage buildMqtt5Connect(String clientId, boolean cleanStart, int sessionExpirySeconds) {
        MqttProperties props = new MqttProperties();
        if (sessionExpirySeconds > 0) {
            props.add(new MqttProperties.IntegerProperty(
                    MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value(), sessionExpirySeconds
            ));
        }
        return MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId(clientId)
                .cleanSession(cleanStart)
                .properties(props)
                .keepAlive(60)
                .build();
    }

    private static MqttBrokerMessageHandler newHandler(
            LocalSubscriptionRegistry subRegistry,
            PersistentSessionStore sessionStore
    ) {
        ClientAuthenticator allowAll = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }
        };
        MqttBrokerMessageHandler handler = new MqttBrokerMessageHandler(
                new LocalSessionRegistry(),
                subRegistry,
                new RetainedMessageStore() {
                    @Override
                    public void saveOrRemove(RetainedMessage message) {
                    }

                    @Override
                    public java.util.List<RetainedMessage> findByTopicFilter(String topicFilter) {
                        return java.util.List.of();
                    }

                    @Override
                    public RetainedStoreMetrics metrics() {
                        return new RetainedStoreMetrics(0, 0, 0, 0, 0, 0);
                    }

                    @Override
                    public void close() {
                    }
                },
                allowAll,
                ClientBlacklist.NOOP,
                new AllowAllAclAuthorizer(),
                new SharedSubscriptionManager(),
                null,
                false,
                false,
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
        handler.setPersistentSessionStore(sessionStore);
        return handler;
    }
}
