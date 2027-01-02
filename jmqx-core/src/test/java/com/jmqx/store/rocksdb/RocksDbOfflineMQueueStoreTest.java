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

import com.jmqx.session.OfflineMessageQueue;
import com.jmqx.session.QueuedPublish;
import com.jmqx.session.SessionStateManager;
import io.netty.handler.codec.mqtt.MqttProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RocksDbOfflineMQueueStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void persistsAcrossEngineReopenAndSkipsExpiredMessages() {
        String dbPath = tempDir.resolve("mqueue-reopen").toString();
        long futureExpiry = System.currentTimeMillis() + 60_000L;
        long pastExpiry = System.currentTimeMillis() - 1_000L;

        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbOfflineMQueueStore store = new RocksDbOfflineMQueueStore(engine);
            SessionStateManager manager = new SessionStateManager(null, 10, OfflineMessageQueue.OverflowPolicy.DROP_OLDEST, store);
            manager.onConnect("client-a", false, 3600L, 16, 0);

            assertEquals(
                    OfflineMessageQueue.EnqueueResult.ENQUEUED,
                    manager.enqueue("client-a", new QueuedPublish("sensors/1", "m1".getBytes(StandardCharsets.UTF_8), 1, false, 0L, MqttProperties.NO_PROPERTIES, 7))
            );
            assertEquals(
                    OfflineMessageQueue.EnqueueResult.ENQUEUED,
                    manager.enqueue("client-a", new QueuedPublish("sensors/2", "m2".getBytes(StandardCharsets.UTF_8), 2, true, futureExpiry, MqttProperties.NO_PROPERTIES, 9))
            );
            // MQTT 5 properties survive the round trip through RocksDB (record version 2).
            MqttProperties properties = new MqttProperties();
            properties.add(new MqttProperties.StringProperty(MqttProperties.CONTENT_TYPE, "text/plain"));
            properties.add(new MqttProperties.UserProperty("k", "v"));
            assertEquals(
                    OfflineMessageQueue.EnqueueResult.ENQUEUED,
                    manager.enqueue("client-a", new QueuedPublish("sensors/3", "m3".getBytes(StandardCharsets.UTF_8), 1, false, 0L, properties, 0))
            );
            // Insert an already-expired record directly into RocksDB to verify loadAll skips and cleans it up.
            long expiredSeq = store.append("client-a", new QueuedPublish("sensors/old", "expired".getBytes(StandardCharsets.UTF_8), 1, false, pastExpiry, MqttProperties.NO_PROPERTIES));
            assertTrue(expiredSeq > 0L);
        }

        try (UnifiedRocksDbEngine reopened = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbOfflineMQueueStore store = new RocksDbOfflineMQueueStore(reopened);
            SessionStateManager manager = new SessionStateManager(null, 10, OfflineMessageQueue.OverflowPolicy.DROP_OLDEST, store);
            manager.onConnect("client-a", false, 3600L, 16, 0);

            QueuedPublish first = manager.pollQueued("client-a");
            assertNotNull(first);
            assertEquals("sensors/1", first.topic());
            assertArrayEquals("m1".getBytes(StandardCharsets.UTF_8), first.payload());
            assertEquals(1, first.qos());
            assertEquals(false, first.retain());
            assertEquals(7, first.subscriptionId());

            QueuedPublish second = manager.pollQueued("client-a");
            assertNotNull(second);
            assertEquals("sensors/2", second.topic());
            assertArrayEquals("m2".getBytes(StandardCharsets.UTF_8), second.payload());
            assertEquals(2, second.qos());
            assertEquals(true, second.retain());
            assertEquals(9, second.subscriptionId());

            QueuedPublish third = manager.pollQueued("client-a");
            assertNotNull(third);
            assertEquals("sensors/3", third.topic());
            assertEquals("text/plain",
                    ((MqttProperties.StringProperty) third.properties().getProperty(MqttProperties.CONTENT_TYPE)).value());

            assertNull(manager.pollQueued("client-a"));
            assertTrue(store.loadAll("client-a").isEmpty());
        }
    }

    @Test
    void cleanStartPurgesOnlyTargetClient() {
        String dbPath = tempDir.resolve("mqueue-clean-start").toString();

        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbOfflineMQueueStore store = new RocksDbOfflineMQueueStore(engine);
            SessionStateManager manager = new SessionStateManager(null, 10, OfflineMessageQueue.OverflowPolicy.DROP_OLDEST, store);
            manager.onConnect("c1", false, 3600L, 16, 0);
            manager.onConnect("c2", false, 3600L, 16, 0);

            manager.enqueue("c1", new QueuedPublish("t/1", "a".getBytes(StandardCharsets.UTF_8), 1, false, 0L, MqttProperties.NO_PROPERTIES));
            manager.enqueue("c2", new QueuedPublish("t/2", "b".getBytes(StandardCharsets.UTF_8), 1, false, 0L, MqttProperties.NO_PROPERTIES));

            manager.onConnect("c1", true, 3600L, 16, 0);

            assertTrue(store.loadAll("c1").isEmpty());
            assertEquals(1, store.loadAll("c2").size());
        }
    }

    @Test
    void dropOldestDeletesEvictedRecordFromRocksDb() {
        String dbPath = tempDir.resolve("mqueue-drop-oldest").toString();

        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbOfflineMQueueStore store = new RocksDbOfflineMQueueStore(engine);
            SessionStateManager manager = new SessionStateManager(null, 2, OfflineMessageQueue.OverflowPolicy.DROP_OLDEST, store);
            manager.onConnect("bounded", false, 3600L, 16, 0);

            manager.enqueue("bounded", new QueuedPublish("t/1", "1".getBytes(StandardCharsets.UTF_8), 1, false, 0L, MqttProperties.NO_PROPERTIES));
            manager.enqueue("bounded", new QueuedPublish("t/2", "2".getBytes(StandardCharsets.UTF_8), 1, false, 0L, MqttProperties.NO_PROPERTIES));
            assertEquals(
                    OfflineMessageQueue.EnqueueResult.DROPPED_OLDEST_AND_ENQUEUED,
                    manager.enqueue("bounded", new QueuedPublish("t/3", "3".getBytes(StandardCharsets.UTF_8), 1, false, 0L, MqttProperties.NO_PROPERTIES))
            );

            List<com.jmqx.store.mqueue.OfflineMQueueStore.StoredQueuedPublish> remaining = store.loadAll("bounded");
            assertEquals(2, remaining.size());
            assertEquals("t/2", remaining.get(0).publish().topic());
            assertEquals("t/3", remaining.get(1).publish().topic());
        }
    }
}
