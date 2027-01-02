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
import com.jmqx.store.qos.Qos1InflightMessage;
import com.jmqx.store.qos.Qos2InboundInflightMessage;
import com.jmqx.store.qos.Qos2OutboundInflightMessage;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedStoreProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnifiedRocksDbEngineTest {
    @TempDir
    Path tempDir;

    @Test
    void shouldShareSingleRocksDbAcrossNineColumnFamiliesAndSupportRetainedIndexAndTtl() throws Exception {
        Path dbPath = tempDir.resolve("unified-db");
        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath.toString(), StorageDurabilityMode.BALANCED)) {
            assertEquals(9, engine.columnFamilyCount());

            RetainedStoreProperties retainedProps = new RetainedStoreProperties();
            retainedProps.setRetainedEnabled(true);
            RocksDbRetainedMessageStore retainedStore = new RocksDbRetainedMessageStore(engine, retainedProps);
            RocksDbQos1InflightStore qos1Store = new RocksDbQos1InflightStore(engine);
            RocksDbQos2InflightStore qos2Store = new RocksDbQos2InflightStore(engine);
            RocksDbWillMessageStore willStore = new RocksDbWillMessageStore(engine);
            try {

                long future = System.currentTimeMillis() + 60_000L;
                long shortTtl = System.currentTimeMillis() + 80L;
                retainedStore.saveOrRemove(new RetainedMessage("sensor/room1/temp", "22".getBytes(StandardCharsets.UTF_8), 1, true, future));
                retainedStore.saveOrRemove(new RetainedMessage("sensor/room2/temp", "24".getBytes(StandardCharsets.UTF_8), 1, true, 0L));
                retainedStore.saveOrRemove(new RetainedMessage("sensor", "root".getBytes(StandardCharsets.UTF_8), 0, true, 0L));
                retainedStore.saveOrRemove(new RetainedMessage("sensor/temp/expired", "old".getBytes(StandardCharsets.UTF_8), 0, true, shortTtl));

                List<RetainedMessage> plusMatches = retainedStore.findByTopicFilter("sensor/+/temp");
                assertEquals(2, plusMatches.size());

                List<RetainedMessage> hashMatches = retainedStore.findByTopicFilter("sensor/#");
                assertTrue(hashMatches.stream().anyMatch(m -> "sensor".equals(m.topic())));
                assertTrue(hashMatches.stream().anyMatch(m -> "sensor/room1/temp".equals(m.topic())));

                Thread.sleep(120L);
                assertTrue(retainedStore.findByTopicFilter("sensor/temp/expired").isEmpty());

                qos1Store.save("c1", new Qos1InflightMessage(7, "t/1", new byte[]{1}, System.currentTimeMillis(), 0));
                qos1Store.save("c1", new Qos1InflightMessage(42, "t/2", new byte[]{2}, System.currentTimeMillis(), 0));
                assertEquals(42, qos1Store.maxPacketId("c1"));

                qos2Store.saveOutbound("c1", new Qos2OutboundInflightMessage(99, "t/q2", new byte[]{9}, 1, System.currentTimeMillis()));
                qos2Store.saveInbound("c1", Qos2InboundInflightMessage.waitingPubRel(12, "t/in", new byte[]{3}, true));
                assertEquals(99, qos2Store.maxOutboundPacketId("c1"));
                assertTrue(qos2Store.getInbound("c1", 12).isPresent());
                // A record without the later expiry/properties fields decodes with defaults.
                assertEquals(0L, qos2Store.getInbound("c1", 12).orElseThrow().expireAtMs());
                io.netty.handler.codec.mqtt.MqttProperties inboundProperties = new io.netty.handler.codec.mqtt.MqttProperties();
                inboundProperties.add(new io.netty.handler.codec.mqtt.MqttProperties.StringProperty(
                        io.netty.handler.codec.mqtt.MqttProperties.RESPONSE_TOPIC, "reply/to"));
                long inboundExpiry = System.currentTimeMillis() + 60_000L;
                qos2Store.saveInbound("c1", Qos2InboundInflightMessage.waitingPubRel(13, "t/in2", new byte[]{4}, false,
                        inboundExpiry, inboundProperties));
                Qos2InboundInflightMessage reread = qos2Store.getInbound("c1", 13).orElseThrow();
                assertEquals(inboundExpiry, reread.expireAtMs());
                assertEquals("reply/to", ((io.netty.handler.codec.mqtt.MqttProperties.StringProperty)
                        reread.mqtt5Properties().getProperty(io.netty.handler.codec.mqtt.MqttProperties.RESPONSE_TOPIC)).value());

                willStore.save("c1", new WillMessage("will/c1", "bye".getBytes(StandardCharsets.UTF_8), 1, true, 15L, 60L));
                WillMessage will = willStore.get("c1").orElseThrow();
                assertEquals("will/c1", will.topic());
                assertArrayEquals("bye".getBytes(StandardCharsets.UTF_8), will.payload());
                assertEquals(15L, will.willDelayIntervalSeconds());
                assertEquals(60L, will.messageExpiryIntervalSeconds());
            } finally {
                retainedStore.close();
                qos1Store.close();
                qos2Store.close();
                willStore.close();
            }
        }
    }
}
