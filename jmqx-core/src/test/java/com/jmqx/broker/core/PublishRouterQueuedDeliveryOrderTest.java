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

import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.session.OfflineMessageQueue;
import com.jmqx.session.QueuedPublish;
import com.jmqx.session.SessionStateManager;
import com.jmqx.store.async.AsyncQos1InflightStore;
import com.jmqx.store.async.SharedAsyncStoreExecutor;
import com.jmqx.store.mqueue.OfflineMQueueStore;
import com.jmqx.store.qos.Qos1InflightMessage;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InboundInflightMessage;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.qos.Qos2OutboundInflightMessage;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The persisted offline-queue copy of a message handed to a client is deleted only after the message is
 * known to be durable elsewhere, so a crash in between cannot lose it from both places.
 */
class PublishRouterQueuedDeliveryOrderTest {
    private static final Logger LOG = Logger.getLogger(PublishRouterQueuedDeliveryOrderTest.class.getName());

    @Test
    void shouldDeleteQueuedCopyOfQos1MessageAfterItsAsyncInflightSave() throws Exception {
        List<String> events = new CopyOnWriteArrayList<>();
        RecordingOfflineQueueStore queue = new RecordingOfflineQueueStore(events);
        SharedAsyncStoreExecutor executor = new SharedAsyncStoreExecutor("drain-order", 1024, 2, 0);
        // The inflight save stalls inside the store so the test can look at the queue copy meanwhile.
        CountDownLatch saveEntered = new CountDownLatch(1);
        CountDownLatch releaseSave = new CountDownLatch(1);
        Qos1InflightStore qos1 = new AsyncQos1InflightStore(recordingQos1(events, saveEntered, releaseSave), executor);
        try {
            Fixture fixture = new Fixture(queue, qos1, Qos2InflightStore.NOOP);
            fixture.enqueue(1);
            fixture.drain();
            assertTrue(saveEntered.await(5, TimeUnit.SECONDS), "inflight save was not executed");
            // The save is in flight: the queue copy must still exist.
            assertEquals(List.of("removeClient", "append"), List.copyOf(events), "queue copy deleted before the inflight save ran: " + events);
            releaseSave.countDown();
            executor.close();

            assertEquals(List.of("removeClient", "append", "save", "delete"), events);
            assertEquals(MqttQoS.AT_LEAST_ONCE, fixture.singlePublish().fixedHeader().qosLevel());
        } finally {
            releaseSave.countDown();
            executor.close();
        }
    }

    @Test
    void shouldDeleteQueuedCopyOfQos2MessageAfterItsSynchronousInflightSave() {
        List<String> events = new CopyOnWriteArrayList<>();
        Qos2InflightStore qos2 = recordingQos2(events);
        Fixture fixture = new Fixture(new RecordingOfflineQueueStore(events), Qos1InflightStore.NOOP, qos2);

        fixture.enqueue(2);
        fixture.drain();

        assertEquals(List.of("removeClient", "append", "saveOutbound", "delete"), events);
        assertEquals(MqttQoS.EXACTLY_ONCE, fixture.singlePublish().fixedHeader().qosLevel());
    }

    @Test
    void shouldDeleteQueuedCopyOfQos0MessageRightAfterSending() {
        List<String> events = new CopyOnWriteArrayList<>();
        Fixture fixture = new Fixture(new RecordingOfflineQueueStore(events), Qos1InflightStore.NOOP, Qos2InflightStore.NOOP);

        fixture.enqueue(0);
        fixture.drain();

        assertEquals(List.of("removeClient", "append", "delete"), events);
        assertEquals(MqttQoS.AT_MOST_ONCE, fixture.singlePublish().fixedHeader().qosLevel());
    }

    private static Qos1InflightStore recordingQos1(List<String> events, CountDownLatch saveEntered, CountDownLatch releaseSave) {
        return new Qos1InflightStore() {
            @Override
            public void save(String clientId, Qos1InflightMessage message) {
                saveEntered.countDown();
                try {
                    releaseSave.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                events.add("save");
            }

            @Override
            public void remove(String clientId, int packetId) {
            }

            @Override
            public void removeClient(String clientId) {
            }

            @Override
            public List<Qos1InflightMessage> listByClient(String clientId) {
                return List.of();
            }

            @Override
            public int maxPacketId(String clientId) {
                return 0;
            }
        };
    }

    private static Qos2InflightStore recordingQos2(List<String> events) {
        return new Qos2InflightStore() {
            @Override
            public void saveOutbound(String clientId, Qos2OutboundInflightMessage message) {
                events.add("saveOutbound");
            }

            @Override
            public void removeOutbound(String clientId, int packetId) {
            }

            @Override
            public void removeOutboundClient(String clientId) {
            }

            @Override
            public List<Qos2OutboundInflightMessage> listOutbound(String clientId) {
                return List.of();
            }

            @Override
            public int maxOutboundPacketId(String clientId) {
                return 0;
            }

            @Override
            public void saveInbound(String clientId, Qos2InboundInflightMessage message) {
            }

            @Override
            public void removeInbound(String clientId, int packetId) {
            }

            @Override
            public void removeInboundClient(String clientId) {
            }

            @Override
            public java.util.Optional<Qos2InboundInflightMessage> getInbound(String clientId, int packetId) {
                return java.util.Optional.empty();
            }

            @Override
            public List<Qos2InboundInflightMessage> listInbound(String clientId) {
                return List.of();
            }
        };
    }

    private static final class RecordingOfflineQueueStore implements OfflineMQueueStore {
        private final List<String> events;
        private final AtomicLong sequence = new AtomicLong();

        RecordingOfflineQueueStore(List<String> events) {
            this.events = events;
        }

        @Override
        public long append(String clientId, QueuedPublish publish) {
            events.add("append");
            return sequence.incrementAndGet();
        }

        @Override
        public void delete(String clientId, long seq) {
            events.add("delete");
        }

        @Override
        public void removeClient(String clientId) {
            events.add("removeClient");
        }

        @Override
        public List<StoredQueuedPublish> loadAll(String clientId) {
            return List.of();
        }
    }

    /** A client with a recorded storage sequence whose queue copy survives until deleted explicitly. */
    private static final class Fixture {
        private final SessionStateManager states;
        private final PublishRouter router;
        // No encoder: the test reads the PUBLISH objects the router writes.
        private final EmbeddedChannel channel = new EmbeddedChannel();
        private final LocalSessionRegistry sessions = new LocalSessionRegistry();

        Fixture(OfflineMQueueStore queue, Qos1InflightStore qos1, Qos2InflightStore qos2) {
            states = new SessionStateManager(null, 100, OfflineMessageQueue.OverflowPolicy.DROP_OLDEST, queue);
            sessions.register(new ClientSession("c", channel, "mqtt", false, 3600L, "u", "127.0.0.1", 60, false,
                Instant.now(), MqttVersion.MQTT_3_1_1));
            router = new PublishRouter(
                sessions,
                new LocalSubscriptionRegistry(),
                new DefaultGlobalSubscriptionRegistry(),
                new SharedSubscriptionManager(),
                new BrokerInflightManager(qos1, qos2, LOG),
                (topic, payload, publishQos, targetPlans) -> {
                },
                "node-1",
                2,
                true,
                states,
                LOG
            );
        }

        void enqueue(int qos) {
            states.onConnect("c", true, 0L, 65535, 0);
            states.enqueue("c", new QueuedPublish("t", new byte[]{1}, qos, false, 0L, MqttProperties.NO_PROPERTIES));
        }

        void drain() {
            router.drainQueuedMessages("c", channel);
        }

        MqttPublishMessage singlePublish() {
            Object outbound = channel.readOutbound();
            assertEquals(MqttMessageType.PUBLISH, ((MqttMessage) outbound).fixedHeader().messageType());
            return (MqttPublishMessage) outbound;
        }
    }
}
