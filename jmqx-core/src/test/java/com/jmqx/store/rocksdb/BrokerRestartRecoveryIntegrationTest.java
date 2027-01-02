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

import com.jmqx.broker.core.WillMessage;
import com.jmqx.router.SubscriptionOptions;
import com.jmqx.session.QueuedPublish;
import com.jmqx.store.mqueue.OfflineMQueueStore;
import com.jmqx.store.qos.Qos1InflightMessage;
import com.jmqx.store.qos.Qos2InboundInflightMessage;
import com.jmqx.store.qos.Qos2InboundState;
import com.jmqx.store.qos.Qos2OutboundInflightMessage;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedStoreProperties;
import com.jmqx.store.session.PersistentSessionStore;
import io.netty.handler.codec.mqtt.MqttProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerRestartRecoveryIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldRecoverQos1Qos2WillRetainedSessionAndMQueueAcrossRestart() {
        String dbPath = tempDir.resolve("unified-recovery").toString();
        long futureExpiryMs = System.currentTimeMillis() + 60_000L;

        MqttProperties userProps = new MqttProperties();
        userProps.add(new MqttProperties.UserProperty("trace-id", "abc-123"));

        // Phase 1: persist state across all 6 broker column families, then close engine.
        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbQos1InflightStore qos1 = new RocksDbQos1InflightStore(engine);
            RocksDbQos2InflightStore qos2 = new RocksDbQos2InflightStore(engine);
            RocksDbWillMessageStore will = new RocksDbWillMessageStore(engine);
            RocksDbRetainedMessageStore retained = new RocksDbRetainedMessageStore(engine, new RetainedStoreProperties());
            RocksDbPersistentSessionStore sessions = new RocksDbPersistentSessionStore(engine);
            RocksDbOfflineMQueueStore mqueue = new RocksDbOfflineMQueueStore(engine);

            qos1.save("c1", new Qos1InflightMessage(11, "t/q1/a", bytes("p11"), 1000L, 1));
            qos1.save("c1", new Qos1InflightMessage(12, "t/q1/b", bytes("p12"), 1001L, 0));
            qos1.save("c1", new Qos1InflightMessage(99, "t/q1/del", bytes("gone"), 1002L, 0));
            qos1.remove("c1", 99);
            qos1.save("c2", new Qos1InflightMessage(5, "t/q1/c2", bytes("p5"), 1003L, 2));

            qos2.saveOutbound("c1", new Qos2OutboundInflightMessage(21, "t/q2/o1", bytes("o21"), 0, 2000L));
            qos2.saveOutbound("c1", new Qos2OutboundInflightMessage(22, "t/q2/o2", bytes("o22"), 1, 2001L));
            qos2.saveInbound("c1", Qos2InboundInflightMessage.waitingPubRel(
                31, "t/q2/i1", bytes("i31"), true, futureExpiryMs, userProps
            ));
            qos2.saveInbound("c1", Qos2InboundInflightMessage.waitingPubRel(
                32, "t/q2/i2", bytes("i32"), false, futureExpiryMs, MqttProperties.NO_PROPERTIES
            ).toCompleted());

            will.save("c1", new WillMessage("clients/c1/status", bytes("offline"), 1, true, 15L, 120L));

            retained.saveOrRemove(new RetainedMessage("sensors/a", bytes("23.5"), 1, true, futureExpiryMs));
            retained.saveOrRemove(new RetainedMessage("sensors/b", bytes("99.9"), 2, true));
            retained.saveOrRemove(new RetainedMessage("sensors/b", new byte[0], 0, true));

            sessions.save(new PersistentSessionStore.PersistedSession(
                "c1",
                3600L,
                futureExpiryMs,
                Map.of("sensors/#", new SubscriptionOptions(1, true, true, 1, 7))
            ));

            mqueue.append("c1", new QueuedPublish("offline/t1", bytes("m1"), 1, false, futureExpiryMs, userProps));
            mqueue.append("c1", new QueuedPublish("offline/t2", bytes("m2"), 2, true, 0L, MqttProperties.NO_PROPERTIES));
        }

        // Phase 2: reopen engine on the same directory and verify lossless recovery, then delete c1 state.
        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbQos1InflightStore qos1 = new RocksDbQos1InflightStore(engine);
            RocksDbQos2InflightStore qos2 = new RocksDbQos2InflightStore(engine);
            RocksDbWillMessageStore will = new RocksDbWillMessageStore(engine);
            RocksDbRetainedMessageStore retained = new RocksDbRetainedMessageStore(engine, new RetainedStoreProperties());
            RocksDbPersistentSessionStore sessions = new RocksDbPersistentSessionStore(engine);
            RocksDbOfflineMQueueStore mqueue = new RocksDbOfflineMQueueStore(engine);

            List<Qos1InflightMessage> c1Qos1 = qos1.listByClient("c1");
            assertEquals(2, c1Qos1.size());
            assertEquals(12, qos1.maxPacketId("c1"));
            assertArrayEquals(bytes("p11"), c1Qos1.get(0).payload());
            assertEquals(1, qos1.listByClient("c2").size());

            List<Qos2OutboundInflightMessage> c1Out = qos2.listOutbound("c1");
            assertEquals(2, c1Out.size());
            assertEquals(22, qos2.maxOutboundPacketId("c1"));
            assertEquals(1, c1Out.get(1).state());

            Optional<Qos2InboundInflightMessage> in31 = qos2.getInbound("c1", 31);
            assertTrue(in31.isPresent());
            assertEquals(Qos2InboundState.WAIT_PUBREL, in31.get().inboundState());
            assertTrue(in31.get().retain());
            assertEquals(futureExpiryMs, in31.get().expireAtMs());
            assertEquals(2, qos2.listInbound("c1").size());
            assertEquals(Qos2InboundState.COMPLETED, qos2.getInbound("c1", 32).orElseThrow().inboundState());

            WillMessage recoveredWill = will.get("c1").orElseThrow();
            assertEquals("clients/c1/status", recoveredWill.topic());
            assertArrayEquals(bytes("offline"), recoveredWill.payload());
            assertEquals(15L, recoveredWill.willDelayIntervalSeconds());
            assertEquals(120L, recoveredWill.messageExpiryIntervalSeconds());

            List<RetainedMessage> matchedRetained = retained.findByTopicFilter("sensors/#");
            assertEquals(1, matchedRetained.size());
            assertEquals("sensors/a", matchedRetained.get(0).topic());
            assertArrayEquals(bytes("23.5"), matchedRetained.get(0).payload());

            PersistentSessionStore.PersistedSession recoveredSession = sessions.load("c1").orElseThrow();
            assertEquals(3600L, recoveredSession.sessionExpiryIntervalSeconds());
            SubscriptionOptions recoveredOpts = recoveredSession.subscriptions().get("sensors/#");
            assertEquals(1, recoveredOpts.qos());
            assertTrue(recoveredOpts.noLocal());
            assertTrue(recoveredOpts.retainAsPublished());
            assertEquals(7, recoveredOpts.subscriptionId());

            List<OfflineMQueueStore.StoredQueuedPublish> queued = mqueue.loadAll("c1");
            assertEquals(2, queued.size());
            assertEquals("offline/t1", queued.get(0).publish().topic());
            assertArrayEquals(bytes("m2"), queued.get(1).publish().payload());

            // Remove c1 state to verify batch deletions persist too.
            qos1.removeClient("c1");
            qos2.removeOutboundClient("c1");
            qos2.removeInboundClient("c1");
            will.remove("c1");
            sessions.delete("c1");
            mqueue.removeClient("c1");
        }

        // Phase 3: reopen and confirm deletions persisted while c2 remains intact.
        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbQos1InflightStore qos1 = new RocksDbQos1InflightStore(engine);
            RocksDbQos2InflightStore qos2 = new RocksDbQos2InflightStore(engine);
            RocksDbWillMessageStore will = new RocksDbWillMessageStore(engine);
            RocksDbPersistentSessionStore sessions = new RocksDbPersistentSessionStore(engine);
            RocksDbOfflineMQueueStore mqueue = new RocksDbOfflineMQueueStore(engine);

            assertTrue(qos1.listByClient("c1").isEmpty());
            assertEquals(1, qos1.listByClient("c2").size());
            assertTrue(qos2.listOutbound("c1").isEmpty());
            assertTrue(qos2.listInbound("c1").isEmpty());
            assertTrue(will.get("c1").isEmpty());
            assertTrue(sessions.load("c1").isEmpty());
            assertTrue(mqueue.loadAll("c1").isEmpty());
        }
    }

    @Test
    void shouldSupportStandaloneQos1AndQos2RocksDbStores() {
        String q1Path = tempDir.resolve("standalone-qos1").toString();
        String q2Path = tempDir.resolve("standalone-qos2").toString();

        try (RocksDbQos1InflightStore qos1 = new RocksDbQos1InflightStore(q1Path);
             RocksDbQos2InflightStore qos2 = new RocksDbQos2InflightStore(q2Path)) {
            qos1.save("solo", new Qos1InflightMessage(1, "s/1", bytes("v1"), 100L, 0));
            qos1.save("solo", new Qos1InflightMessage(2, "s/2", bytes("v2"), 101L, 0));
            assertEquals(2, qos1.listByClient("solo").size());
            assertEquals(2, qos1.maxPacketId("solo"));
            qos1.remove("solo", 1);
            assertEquals(1, qos1.listByClient("solo").size());
            qos1.removeClient("solo");
            assertTrue(qos1.listByClient("solo").isEmpty());

            qos2.saveOutbound("solo", new Qos2OutboundInflightMessage(3, "s/o", bytes("vo"), 0, 200L));
            qos2.saveInbound("solo", Qos2InboundInflightMessage.waitingPubRel(4, "s/i", bytes("vi"), false));
            assertEquals(3, qos2.maxOutboundPacketId("solo"));
            assertTrue(qos2.getInbound("solo", 4).isPresent());
            qos2.removeOutbound("solo", 3);
            qos2.removeInbound("solo", 4);
            assertTrue(qos2.listOutbound("solo").isEmpty());
            assertTrue(qos2.listInbound("solo").isEmpty());
        }
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
