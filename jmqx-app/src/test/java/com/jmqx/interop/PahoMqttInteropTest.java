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

package com.jmqx.interop;

import com.jmqx.acl.AllowAllAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.common.BrokerProperties;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedStoreProperties;
import com.jmqx.store.rocksdb.RocksDbOfflineMQueueStore;
import com.jmqx.store.rocksdb.RocksDbPersistentSessionStore;
import com.jmqx.store.rocksdb.RocksDbQos1InflightStore;
import com.jmqx.store.rocksdb.RocksDbQos2InflightStore;
import com.jmqx.store.rocksdb.RocksDbRetainedMessageStore;
import com.jmqx.store.rocksdb.RocksDbWillMessageStore;
import com.jmqx.store.rocksdb.StorageDurabilityMode;
import com.jmqx.store.rocksdb.UnifiedRocksDbEngine;
import com.jmqx.transport.ConnectionMetrics;
import com.jmqx.transport.NettyMqttEndpointServer;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.eclipse.paho.mqttv5.client.IMqttToken;
import org.eclipse.paho.mqttv5.client.MqttCallback;
import org.eclipse.paho.mqttv5.client.MqttDisconnectResponse;
import org.eclipse.paho.mqttv5.common.MqttException;
import org.eclipse.paho.mqttv5.common.MqttSubscription;
import org.eclipse.paho.mqttv5.common.packet.MqttProperties;
import org.eclipse.paho.mqttv5.common.packet.UserProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end interoperability suite using real Eclipse Paho MQTT v3.1.1 and MQTT v5.0 clients
 * against a live embedded JMQX broker (TCP + WebSocket + RocksDB persistence).
 */
class PahoMqttInteropTest {
    private static final long TIMEOUT_SECONDS = 10L;

    @TempDir
    static Path tempDir;

    private static UnifiedRocksDbEngine rocksDb;
    private static RocksDbRetainedMessageStore retainedStore;
    private static MqttBrokerMessageHandler brokerHandler;
    private static NettyMqttEndpointServer tcpServer;
    private static NettyMqttEndpointServer wsServer;
    private static String tcpUrl;
    private static String wsUrl;

    @BeforeAll
    static void startBroker() throws Exception {
        int tcpPort = freePort();
        int wsPort = freePort();
        tcpUrl = "tcp://127.0.0.1:" + tcpPort;
        wsUrl = "ws://127.0.0.1:" + wsPort + "/mqtt";

        rocksDb = new UnifiedRocksDbEngine(tempDir.resolve("rocksdb").toString(), StorageDurabilityMode.BALANCED);
        retainedStore = new RocksDbRetainedMessageStore(rocksDb, new RetainedStoreProperties());
        RocksDbQos1InflightStore qos1Store = new RocksDbQos1InflightStore(rocksDb);
        RocksDbQos2InflightStore qos2Store = new RocksDbQos2InflightStore(rocksDb);
        RocksDbWillMessageStore willStore = new RocksDbWillMessageStore(rocksDb);
        RocksDbOfflineMQueueStore mqueueStore = new RocksDbOfflineMQueueStore(rocksDb);
        RocksDbPersistentSessionStore persistentSessionStore = new RocksDbPersistentSessionStore(rocksDb);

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

        brokerHandler = new MqttBrokerMessageHandler(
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
            qos1Store,
            qos2Store,
            willStore,
            1024 * 1024,
            new DefaultGlobalSubscriptionRegistry(),
            "interop-node",
            cmd -> {
                if ("retained.message".equals(cmd.namespace())) {
                    if ("remove".equals(cmd.operation())) {
                        retainedStore.saveOrRemove(new RetainedMessage(cmd.key(), new byte[0], 0, true));
                    } else if ("upsert".equals(cmd.operation()) && cmd.value() != null) {
                        String[] parts = cmd.value().split("\\|", 3);
                        int qos = Integer.parseInt(parts[0]);
                        long expireAtMs = parts.length == 3 ? Long.parseLong(parts[1]) : 0L;
                        byte[] payload = Base64.getDecoder().decode(parts[parts.length - 1]);
                        retainedStore.saveOrRemove(new RetainedMessage(cmd.key(), payload, qos, true, expireAtMs));
                    }
                }
                return 1L;
            },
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
        brokerHandler.setOfflineMQueueStore(mqueueStore);
        brokerHandler.setPersistentSessionStore(persistentSessionStore);

        BrokerProperties props = new BrokerProperties();
        props.setHost("127.0.0.1");
        props.setPort(tcpPort);
        props.setWebsocketEnabled(true);
        props.setWebsocketHost("127.0.0.1");
        props.setWebsocketPort(wsPort);
        props.setWebsocketPath("/mqtt");
        props.setBossThreads(1);
        props.setWorkerThreads(2);

        ConnectionMetrics metrics = new ConnectionMetrics();
        tcpServer = new NettyMqttEndpointServer(
            props, brokerHandler, metrics,
            new NettyMqttEndpointServer.EndpointSpec(true, "127.0.0.1", tcpPort, false, false, null, "mqtt", "MQTT")
        );
        wsServer = new NettyMqttEndpointServer(
            props, brokerHandler, metrics,
            new NettyMqttEndpointServer.EndpointSpec(true, "127.0.0.1", wsPort, false, true, "/mqtt", "ws", "WS")
        );
        tcpServer.start();
        wsServer.start();
    }

    @AfterAll
    static void stopBroker() {
        if (wsServer != null) {
            wsServer.stop();
        }
        if (tcpServer != null) {
            tcpServer.stop();
        }
        if (brokerHandler != null) {
            brokerHandler.shutdown();
        }
        if (retainedStore != null) {
            retainedStore.close();
        }
        if (rocksDb != null) {
            rocksDb.close();
        }
    }

    @Test
    void shouldRoundTripMqtt311AndMqtt5AcrossQos012OverTcpAndWebSocket() throws Exception {
        MqttClient v3Sub = connectV3("paho-v3-sub");
        MqttClient v3Pub = connectV3("paho-v3-pub");
        org.eclipse.paho.mqttv5.client.MqttClient v5Sub = connectV5(tcpUrl, "paho-v5-sub");
        org.eclipse.paho.mqttv5.client.MqttClient v5Pub = connectV5(tcpUrl, "paho-v5-pub");
        org.eclipse.paho.mqttv5.client.MqttClient wsSub = connectV5(wsUrl, "paho-ws-sub");
        org.eclipse.paho.mqttv5.client.MqttClient wsPub = connectV5(wsUrl, "paho-ws-pub");
        try {
            for (int qos = 0; qos <= 2; qos++) {
                String topic = "interop/paho/v3/q" + qos;
                BlockingQueue<String> queue = new LinkedBlockingQueue<>();
                v3Sub.subscribe(topic, qos, (t, msg) -> queue.add(new String(msg.getPayload(), StandardCharsets.UTF_8)));
                MqttMessage v3Msg = new MqttMessage(("v3-qos-" + qos).getBytes(StandardCharsets.UTF_8));
                v3Msg.setQos(qos);
                v3Pub.publish(topic, v3Msg);
                assertEquals("v3-qos-" + qos, queue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }

            for (int qos = 0; qos <= 2; qos++) {
                String topic = "interop/paho/v5/q" + qos;
                BlockingQueue<String> queue = new LinkedBlockingQueue<>();
                v5Sub.setCallback(new StringMessageCallback(topic, queue));
                v5Sub.subscribe(topic, qos);
                org.eclipse.paho.mqttv5.common.MqttMessage msg =
                    new org.eclipse.paho.mqttv5.common.MqttMessage(("v5-qos-" + qos).getBytes(StandardCharsets.UTF_8));
                msg.setQos(qos);
                v5Pub.publish(topic, msg);
                assertEquals("v5-qos-" + qos, queue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }

            // WebSocket MQTT 5.0 QoS 1 round-trip
            BlockingQueue<String> wsQueue = new LinkedBlockingQueue<>();
            wsSub.setCallback(new StringMessageCallback("interop/paho/ws/q1", wsQueue));
            wsSub.subscribe("interop/paho/ws/q1", 1);
            org.eclipse.paho.mqttv5.common.MqttMessage wsMsg =
                new org.eclipse.paho.mqttv5.common.MqttMessage("ws-ok".getBytes(StandardCharsets.UTF_8));
            wsMsg.setQos(1);
            wsPub.publish("interop/paho/ws/q1", wsMsg);
            assertEquals("ws-ok", wsQueue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            // Cross-version interop: v3 -> v5 and v5 -> v3
            BlockingQueue<String> crossToV5 = new LinkedBlockingQueue<>();
            BlockingQueue<String> crossToV3 = new LinkedBlockingQueue<>();
            v5Sub.setCallback(new StringMessageCallback("interop/paho/cross/3to5", crossToV5));
            v5Sub.subscribe("interop/paho/cross/3to5", 1);
            v3Sub.subscribe("interop/paho/cross/5to3", 1, (t, msg) -> crossToV3.add(new String(msg.getPayload(), StandardCharsets.UTF_8)));

            MqttMessage fromV3 = new MqttMessage("from-v3".getBytes(StandardCharsets.UTF_8));
            fromV3.setQos(1);
            v3Pub.publish("interop/paho/cross/3to5", fromV3);
            assertEquals("from-v3", crossToV5.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            org.eclipse.paho.mqttv5.common.MqttMessage fromV5 =
                new org.eclipse.paho.mqttv5.common.MqttMessage("from-v5".getBytes(StandardCharsets.UTF_8));
            fromV5.setQos(1);
            v5Pub.publish("interop/paho/cross/5to3", fromV5);
            assertEquals("from-v5", crossToV3.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } finally {
            closeV3(v3Sub, v3Pub);
            closeV5(v5Sub, v5Pub, wsSub, wsPub);
        }
    }

    @Test
    void shouldPreserveMqtt5PropertiesAndSubscriptionOptions() throws Exception {
        org.eclipse.paho.mqttv5.client.MqttClient pub = connectV5(tcpUrl, "paho-props-pub");
        org.eclipse.paho.mqttv5.client.MqttClient sub = connectV5(tcpUrl, "paho-props-sub");
        try {
            String propsTopic = "interop/paho/props";
            BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> received = new LinkedBlockingQueue<>();
            sub.setCallback(new SimpleMessageCallback(propsTopic, received));
            sub.subscribe(propsTopic, 1);

            MqttProperties props = new MqttProperties();
            props.setContentType("application/json");
            props.setPayloadFormat(true);
            props.setResponseTopic("reply/s1");
            props.setCorrelationData("corr-99".getBytes(StandardCharsets.UTF_8));
            props.setMessageExpiryInterval(60L);
            props.setUserProperties(List.of(
                new UserProperty("trace-id", "paho-trace-1"),
                new UserProperty("device", "sensor-42")
            ));

            org.eclipse.paho.mqttv5.common.MqttMessage outbound =
                new org.eclipse.paho.mqttv5.common.MqttMessage("{\"temp\":22.5}".getBytes(StandardCharsets.UTF_8));
            outbound.setQos(1);
            outbound.setProperties(props);
            pub.publish(propsTopic, outbound);

            org.eclipse.paho.mqttv5.common.MqttMessage inbound = received.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(inbound);
            assertEquals("{\"temp\":22.5}", new String(inbound.getPayload(), StandardCharsets.UTF_8));
            MqttProperties inProps = inbound.getProperties();
            assertNotNull(inProps);
            assertEquals("application/json", inProps.getContentType());
            assertTrue(Boolean.TRUE.equals(inProps.getPayloadFormat()));
            assertEquals("reply/s1", inProps.getResponseTopic());
            assertArrayEquals("corr-99".getBytes(StandardCharsets.UTF_8), inProps.getCorrelationData());
            assertNotNull(inProps.getMessageExpiryInterval());
            assertTrue(inProps.getMessageExpiryInterval() > 0L && inProps.getMessageExpiryInterval() <= 60L);
            assertTrue(inProps.getUserProperties().stream()
                .anyMatch(up -> "trace-id".equals(up.getKey()) && "paho-trace-1".equals(up.getValue())));
            assertTrue(inProps.getUserProperties().stream()
                .anyMatch(up -> "device".equals(up.getKey()) && "sensor-42".equals(up.getValue())));

            // Subscription options: noLocal=true & retainAsPublished=true
            String optsTopic = "interop/paho/sub-opts";
            BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> selfQueue = new LinkedBlockingQueue<>();
            BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> peerQueue = new LinkedBlockingQueue<>();

            MqttSubscription noLocalSub = new MqttSubscription(optsTopic, 1);
            noLocalSub.setNoLocal(true);
            pub.setCallback(new SimpleMessageCallback(optsTopic, selfQueue));
            pub.subscribe(new MqttSubscription[]{noLocalSub});

            MqttSubscription rapSub = new MqttSubscription(optsTopic, 1);
            rapSub.setRetainAsPublished(true);
            sub.setCallback(new SimpleMessageCallback(optsTopic, peerQueue));
            sub.subscribe(new MqttSubscription[]{rapSub});

            org.eclipse.paho.mqttv5.common.MqttMessage retainedLive =
                new org.eclipse.paho.mqttv5.common.MqttMessage("live-rap".getBytes(StandardCharsets.UTF_8));
            retainedLive.setQos(1);
            retainedLive.setRetained(true);
            pub.publish(optsTopic, retainedLive);

            org.eclipse.paho.mqttv5.common.MqttMessage peerMsg = peerQueue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(peerMsg);
            assertEquals("live-rap", new String(peerMsg.getPayload(), StandardCharsets.UTF_8));
            assertTrue(peerMsg.isRetained(), "retainAsPublished=true must preserve retained flag on live delivery");
            assertNull(selfQueue.poll(350, TimeUnit.MILLISECONDS), "noLocal=true must suppress echo to publisher");

            // Clean up retained state
            org.eclipse.paho.mqttv5.common.MqttMessage clearMsg = new org.eclipse.paho.mqttv5.common.MqttMessage(new byte[0]);
            clearMsg.setQos(1);
            clearMsg.setRetained(true);
            pub.publish(optsTopic, clearMsg);
        } finally {
            closeV5(pub, sub);
        }
    }

    @Test
    void shouldSupportRetainedReplayClearAndSysTopicIsolation() throws Exception {
        String topic = "interop/paho/retained/state";
        org.eclipse.paho.mqttv5.client.MqttClient pub = connectV5(tcpUrl, "paho-ret-pub");
        org.eclipse.paho.mqttv5.client.MqttClient s1 = null;
        org.eclipse.paho.mqttv5.client.MqttClient s2 = null;
        org.eclipse.paho.mqttv5.client.MqttClient wildSub = null;
        org.eclipse.paho.mqttv5.client.MqttClient sysSub = null;
        try {
            org.eclipse.paho.mqttv5.common.MqttMessage retained =
                new org.eclipse.paho.mqttv5.common.MqttMessage("online".getBytes(StandardCharsets.UTF_8));
            retained.setQos(1);
            retained.setRetained(true);
            pub.publish(topic, retained);

            s1 = connectV5(tcpUrl, "paho-ret-s1");
            BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> q1 = new LinkedBlockingQueue<>();
            s1.setCallback(new SimpleMessageCallback(topic, q1));
            s1.subscribe(topic, 1);
            org.eclipse.paho.mqttv5.common.MqttMessage replayed = q1.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(replayed);
            assertEquals("online", new String(replayed.getPayload(), StandardCharsets.UTF_8));
            assertTrue(replayed.isRetained());

            // Zero-length payload clears retained entry
            org.eclipse.paho.mqttv5.common.MqttMessage clear = new org.eclipse.paho.mqttv5.common.MqttMessage(new byte[0]);
            clear.setQos(1);
            clear.setRetained(true);
            pub.publish(topic, clear);

            s2 = connectV5(tcpUrl, "paho-ret-s2");
            BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> q2 = new LinkedBlockingQueue<>();
            s2.setCallback(new SimpleMessageCallback(topic, q2));
            s2.subscribe(topic, 1);
            assertNull(q2.poll(350, TimeUnit.MILLISECONDS), "retained entry should be cleared");

            // $SYS isolation: '#' must NOT match $SYS/..., '$SYS/#' MUST match
            String sysTopic = "$SYS/interop/probe";
            wildSub = connectV5(tcpUrl, "paho-sys-wild");
            sysSub = connectV5(tcpUrl, "paho-sys-explicit");
            BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> wildQueue = new LinkedBlockingQueue<>();
            BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> sysQueue = new LinkedBlockingQueue<>();
            wildSub.setCallback(new SimpleMessageCallback(sysTopic, wildQueue));
            wildSub.subscribe("#", 0);
            sysSub.setCallback(new SimpleMessageCallback(sysTopic, sysQueue));
            sysSub.subscribe("$SYS/#", 0);

            // External clients must be denied publishing to $SYS/*, while broker-internal $SYS publishes
            // must be delivered ONLY to explicit $SYS/# subscribers and NOT to '#' wildcard subscribers.
            org.eclipse.paho.mqttv5.common.MqttMessage externalSysAttempt =
                new org.eclipse.paho.mqttv5.common.MqttMessage("spoofed".getBytes(StandardCharsets.UTF_8));
            externalSysAttempt.setQos(0);
            pub.publish(sysTopic, externalSysAttempt);
            assertNull(sysQueue.poll(300, TimeUnit.MILLISECONDS), "external client must not publish to $SYS/*");
            assertNull(wildQueue.poll(100, TimeUnit.MILLISECONDS), "wildcard '#' must not receive external $SYS attempt");

            brokerHandler.publishSystemTopic(sysTopic, "sys-ok".getBytes(StandardCharsets.UTF_8));

            org.eclipse.paho.mqttv5.common.MqttMessage delivered = sysQueue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(delivered);
            assertEquals("sys-ok", new String(delivered.getPayload(), StandardCharsets.UTF_8));
            assertNull(wildQueue.poll(350, TimeUnit.MILLISECONDS), "wildcard '#' must not receive $SYS messages");
        } finally {
            closeV5(pub, s1, s2, wildSub, sysSub);
        }
    }

    @Test
    void shouldDistributeSharedSubscriptionsAcrossPahoV5Workers() throws Exception {
        String filter = "$share/paho-workers/work/items/+";
        BlockingQueue<String> w1 = new LinkedBlockingQueue<>();
        BlockingQueue<String> w2 = new LinkedBlockingQueue<>();

        org.eclipse.paho.mqttv5.client.MqttClient c1 = connectV5(tcpUrl, "paho-share-1");
        org.eclipse.paho.mqttv5.client.MqttClient c2 = connectV5(tcpUrl, "paho-share-2");
        org.eclipse.paho.mqttv5.client.MqttClient pub = connectV5(tcpUrl, "paho-share-pub");
        try {
            c1.setCallback(new StringMessageCallback(null, w1));
            c1.subscribe(filter, 1);
            c2.setCallback(new StringMessageCallback(null, w2));
            c2.subscribe(filter, 1);

            int total = 20;
            for (int i = 0; i < total; i++) {
                org.eclipse.paho.mqttv5.common.MqttMessage msg =
                    new org.eclipse.paho.mqttv5.common.MqttMessage(("job-" + i).getBytes(StandardCharsets.UTF_8));
                msg.setQos(1);
                pub.publish("work/items/batch", msg);
            }

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            while (w1.size() + w2.size() < total && System.nanoTime() < deadline) {
                Thread.sleep(25L);
            }

            assertEquals(total, w1.size() + w2.size(), "expected all 20 shared messages delivered across workers");
            assertTrue(!w1.isEmpty() && !w2.isEmpty(), "expected both workers to receive messages: w1=" + w1.size() + ", w2=" + w2.size());
            Set<String> unique = ConcurrentHashMap.newKeySet();
            unique.addAll(w1);
            unique.addAll(w2);
            assertEquals(total, unique.size(), "shared subscription must not duplicate messages across workers");
        } finally {
            closeV5(c1, c2, pub);
        }
    }

    @Test
    void shouldPersistOfflineQos1MessagesAndDeliverLastWill() throws Exception {
        String durableClientId = "paho-durable-sub";
        org.eclipse.paho.mqttv5.client.MqttConnectionOptions durableOpts =
            new org.eclipse.paho.mqttv5.client.MqttConnectionOptions();
        durableOpts.setCleanStart(false);
        durableOpts.setSessionExpiryInterval(300L);
        durableOpts.setAutomaticReconnect(false);

        org.eclipse.paho.mqttv5.client.MqttClient sub1 =
            new org.eclipse.paho.mqttv5.client.MqttClient(
                tcpUrl, durableClientId, new org.eclipse.paho.mqttv5.client.persist.MemoryPersistence()
            );
        try {
            sub1.connect(durableOpts);
            sub1.subscribe("offline/queue/+", 1);
            sub1.disconnect();
        } finally {
            closeV5(sub1);
        }

        org.eclipse.paho.mqttv5.client.MqttClient pub = connectV5(tcpUrl, "paho-offline-pub");
        try {
            for (int i = 1; i <= 3; i++) {
                org.eclipse.paho.mqttv5.common.MqttMessage msg =
                    new org.eclipse.paho.mqttv5.common.MqttMessage(("queued-" + i).getBytes(StandardCharsets.UTF_8));
                msg.setQos(1);
                pub.publish("offline/queue/" + i, msg);
            }
        } finally {
            closeV5(pub);
        }

        Set<String> replayed = ConcurrentHashMap.newKeySet();
        CountDownLatch allQueued = new CountDownLatch(3);
        org.eclipse.paho.mqttv5.client.MqttClient sub2 =
            new org.eclipse.paho.mqttv5.client.MqttClient(
                tcpUrl, durableClientId, new org.eclipse.paho.mqttv5.client.persist.MemoryPersistence()
            );
        try {
            sub2.setCallback(new MqttCallback() {
                @Override
                public void disconnected(MqttDisconnectResponse disconnectResponse) {
                }

                @Override
                public void mqttErrorOccurred(MqttException exception) {
                }

                @Override
                public void messageArrived(String topic, org.eclipse.paho.mqttv5.common.MqttMessage message) {
                    if (replayed.add(new String(message.getPayload(), StandardCharsets.UTF_8))) {
                        allQueued.countDown();
                    }
                }

                @Override
                public void deliveryComplete(IMqttToken token) {
                }

                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                }

                @Override
                public void authPacketArrived(int reasonCode, MqttProperties properties) {
                }
            });
            sub2.connect(durableOpts);
            assertTrue(allQueued.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "expected 3 offline QoS 1 messages, got " + replayed);
            assertEquals(Set.of("queued-1", "queued-2", "queued-3"), replayed);
        } finally {
            closeV5(sub2);
        }

        // Last Will & Testament on ungraceful disconnect
        String willTopic = "will/paho/status";
        BlockingQueue<String> willQueue = new LinkedBlockingQueue<>();
        org.eclipse.paho.mqttv5.client.MqttClient observer = connectV5(tcpUrl, "paho-will-obs");
        org.eclipse.paho.mqttv5.client.MqttClient dying = null;
        try {
            observer.setCallback(new StringMessageCallback(willTopic, willQueue));
            observer.subscribe(willTopic, 1);

            org.eclipse.paho.mqttv5.client.MqttConnectionOptions willOpts =
                new org.eclipse.paho.mqttv5.client.MqttConnectionOptions();
            willOpts.setCleanStart(true);
            willOpts.setWill(willTopic, new org.eclipse.paho.mqttv5.common.MqttMessage(
                "unexpected-exit".getBytes(StandardCharsets.UTF_8), 1, false, new MqttProperties()
            ));
            dying = new org.eclipse.paho.mqttv5.client.MqttClient(
                tcpUrl, "paho-will-dying", new org.eclipse.paho.mqttv5.client.persist.MemoryPersistence()
            );
            dying.connect(willOpts);
            dying.disconnectForcibly(0, 0, false);

            assertEquals("unexpected-exit", willQueue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } finally {
            closeV5(dying, observer);
        }
    }

    @Test
    void shouldEnforceSessionTakeoverOnDuplicateClientId() throws Exception {
        String sharedId = "paho-takeover-id";
        AtomicBoolean oldDisconnected = new AtomicBoolean(false);
        CountDownLatch oldLostLatch = new CountDownLatch(1);

        org.eclipse.paho.mqttv5.client.MqttClient first =
            new org.eclipse.paho.mqttv5.client.MqttClient(
                tcpUrl, sharedId, new org.eclipse.paho.mqttv5.client.persist.MemoryPersistence()
            );
        first.setCallback(new MqttCallback() {
            @Override
            public void disconnected(MqttDisconnectResponse disconnectResponse) {
                oldDisconnected.set(true);
                oldLostLatch.countDown();
            }

            @Override
            public void mqttErrorOccurred(MqttException exception) {
            }

            @Override
            public void messageArrived(String topic, org.eclipse.paho.mqttv5.common.MqttMessage message) {
            }

            @Override
            public void deliveryComplete(IMqttToken token) {
            }

            @Override
            public void connectComplete(boolean reconnect, String serverURI) {
            }

            @Override
            public void authPacketArrived(int reasonCode, MqttProperties properties) {
            }
        });
        org.eclipse.paho.mqttv5.client.MqttConnectionOptions opts =
            new org.eclipse.paho.mqttv5.client.MqttConnectionOptions();
        opts.setCleanStart(true);
        opts.setAutomaticReconnect(false);
        first.connect(opts);

        org.eclipse.paho.mqttv5.client.MqttClient second =
            new org.eclipse.paho.mqttv5.client.MqttClient(
                tcpUrl, sharedId, new org.eclipse.paho.mqttv5.client.persist.MemoryPersistence()
            );
        org.eclipse.paho.mqttv5.client.MqttClient peer = connectV5(tcpUrl, "paho-takeover-peer");
        try {
            second.connect(opts);
            assertTrue(oldLostLatch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "first client must be disconnected on takeover");
            assertTrue(oldDisconnected.get());
            assertFalse(first.isConnected());
            assertTrue(second.isConnected());

            BlockingQueue<String> queue = new LinkedBlockingQueue<>();
            peer.setCallback(new StringMessageCallback("interop/paho/takeover", queue));
            peer.subscribe("interop/paho/takeover", 1);
            org.eclipse.paho.mqttv5.common.MqttMessage msg =
                new org.eclipse.paho.mqttv5.common.MqttMessage("new-owner-ok".getBytes(StandardCharsets.UTF_8));
            msg.setQos(1);
            second.publish("interop/paho/takeover", msg);
            assertEquals("new-owner-ok", queue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } finally {
            closeV5(first, second, peer);
        }
    }

    private static MqttClient connectV3(String clientId) throws Exception {
        MqttClient client = new MqttClient(tcpUrl, clientId, new MemoryPersistence());
        MqttConnectOptions opts = new MqttConnectOptions();
        opts.setCleanSession(true);
        opts.setAutomaticReconnect(false);
        opts.setConnectionTimeout(10);
        client.connect(opts);
        return client;
    }

    private static org.eclipse.paho.mqttv5.client.MqttClient connectV5(String serverUri, String clientId) throws Exception {
        org.eclipse.paho.mqttv5.client.MqttClient client =
            new org.eclipse.paho.mqttv5.client.MqttClient(
                serverUri, clientId, new org.eclipse.paho.mqttv5.client.persist.MemoryPersistence()
            );
        org.eclipse.paho.mqttv5.client.MqttConnectionOptions opts =
            new org.eclipse.paho.mqttv5.client.MqttConnectionOptions();
        opts.setCleanStart(true);
        opts.setAutomaticReconnect(false);
        opts.setConnectionTimeout(10);
        client.connect(opts);
        return client;
    }

    private static void closeV3(MqttClient... clients) {
        for (MqttClient client : clients) {
            if (client == null) {
                continue;
            }
            try {
                if (client.isConnected()) {
                    client.disconnectForcibly(0, 200);
                }
            } catch (Exception ignored) {
            }
            try {
                client.close(true);
            } catch (Exception ignored) {
            }
        }
    }

    private static void closeV5(org.eclipse.paho.mqttv5.client.MqttClient... clients) {
        for (org.eclipse.paho.mqttv5.client.MqttClient client : clients) {
            if (client == null) {
                continue;
            }
            try {
                if (client.isConnected()) {
                    client.disconnectForcibly(0, 200, true);
                }
            } catch (Exception ignored) {
            }
            try {
                client.close(true);
            } catch (Exception ignored) {
            }
        }
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }

    private static final class SimpleMessageCallback implements MqttCallback {
        private final String expectedTopic;
        private final BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> queue;

        private SimpleMessageCallback(String expectedTopic, BlockingQueue<org.eclipse.paho.mqttv5.common.MqttMessage> queue) {
            this.expectedTopic = expectedTopic;
            this.queue = queue;
        }

        @Override
        public void disconnected(MqttDisconnectResponse disconnectResponse) {
        }

        @Override
        public void mqttErrorOccurred(MqttException exception) {
        }

        @Override
        public void messageArrived(String topic, org.eclipse.paho.mqttv5.common.MqttMessage message) {
            if (expectedTopic.equals(topic)) {
                queue.add(message);
            }
        }

        @Override
        public void deliveryComplete(IMqttToken token) {
        }

        @Override
        public void connectComplete(boolean reconnect, String serverURI) {
        }

        @Override
        public void authPacketArrived(int reasonCode, MqttProperties properties) {
        }
    }

    private static final class StringMessageCallback implements MqttCallback {
        private final String expectedTopic;
        private final BlockingQueue<String> queue;

        private StringMessageCallback(String expectedTopic, BlockingQueue<String> queue) {
            this.expectedTopic = expectedTopic;
            this.queue = queue;
        }

        @Override
        public void disconnected(MqttDisconnectResponse disconnectResponse) {
        }

        @Override
        public void mqttErrorOccurred(MqttException exception) {
        }

        @Override
        public void messageArrived(String topic, org.eclipse.paho.mqttv5.common.MqttMessage message) {
            if (expectedTopic == null || expectedTopic.equals(topic)) {
                queue.add(new String(message.getPayload(), StandardCharsets.UTF_8));
            }
        }

        @Override
        public void deliveryComplete(IMqttToken token) {
        }

        @Override
        public void connectComplete(boolean reconnect, String serverURI) {
        }

        @Override
        public void authPacketArrived(int reasonCode, MqttProperties properties) {
        }
    }
}
