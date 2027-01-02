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

package com.jmqx.store.async;

import com.jmqx.broker.core.AsyncClusterMessageDispatcher;
import com.jmqx.broker.core.ClusterMessageDispatcher;
import com.jmqx.store.qos.Qos2InboundInflightMessage;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.qos.Qos2OutboundInflightMessage;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsyncStoresAndDispatcherTest {

    @Test
    void shouldOrderAsyncQos2OperationsAndDropWritesAfterClose() throws Exception {
        InMemoryQos2Store delegate = new InMemoryQos2Store();
        AsyncQos2InflightStore store = new AsyncQos2InflightStore(delegate, 1024, 1, 50L);

        store.saveOutbound("c1", new Qos2OutboundInflightMessage(1, "t/o1", "a".getBytes(StandardCharsets.UTF_8), 0, 1L));
        store.saveInbound("c1", Qos2InboundInflightMessage.waitingPubRel(2, "t/i1", "b".getBytes(StandardCharsets.UTF_8), false));

        CountDownLatch afterWrites = new CountDownLatch(1);
        store.runAfterPendingWrites("c1", afterWrites::countDown);
        assertTrue(afterWrites.await(5, TimeUnit.SECONDS));

        assertEquals(1, store.listOutbound("c1").size());
        assertEquals(1, store.maxOutboundPacketId("c1"));
        assertTrue(store.getInbound("c1", 2).isPresent());
        assertEquals(1, store.listInbound("c1").size());

        store.removeOutbound("c1", 1);
        store.removeInbound("c1", 2);
        store.removeOutboundClient("c1");
        store.removeInboundClient("c1");

        CountDownLatch afterDeletes = new CountDownLatch(1);
        store.runAfterPendingWrites("c1", afterDeletes::countDown);
        assertTrue(afterDeletes.await(5, TimeUnit.SECONDS));
        assertTrue(store.listOutbound("c1").isEmpty());
        assertTrue(store.listInbound("c1").isEmpty());

        store.close();
        // Post-close writes must be dropped silently instead of touching the closed delegate.
        store.saveOutbound("c1", new Qos2OutboundInflightMessage(9, "t/after", new byte[0], 0, 2L));
        store.saveInbound("c1", Qos2InboundInflightMessage.waitingPubRel(10, "t/after", new byte[0], false));
        store.removeOutbound("c1", 9);
        store.removeInbound("c1", 10);
        store.removeOutboundClient("c1");
        store.removeInboundClient("c1");
        assertTrue(delegate.listOutbound("c1").isEmpty());
        assertTrue(delegate.listInbound("c1").isEmpty());
    }

    @Test
    void shouldDispatchBatchesAndDropUnderBackpressureInAsyncClusterDispatcher() throws Exception {
        CountDownLatch firstDelivered = new CountDownLatch(1);
        CountDownLatch releaseBlock = new CountDownLatch(1);
        AtomicInteger seen = new AtomicInteger();

        ClusterMessageDispatcher blockingDelegate = (topic, payload, qos, plans) -> {
            if (seen.incrementAndGet() == 1) {
                firstDelivered.countDown();
                try {
                    releaseBlock.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };

        Map<String, ClusterMessageDispatcher.DispatchTarget> targets = Map.of(
            "node-2",
            new ClusterMessageDispatcher.DispatchTarget(true, Set.of("g1"))
        );

        try (AsyncClusterMessageDispatcher dispatcher = new AsyncClusterMessageDispatcher(blockingDelegate, 1024, 1, 0L)) {
            // Invalid inputs must be ignored without counting as dispatched or dropped.
            dispatcher.dispatch("", new byte[0], 0, targets);
            dispatcher.dispatch("t/empty", new byte[0], 0, Map.of());

            dispatcher.dispatch("t/first", "1".getBytes(StandardCharsets.UTF_8), 0, targets);
            assertTrue(firstDelivered.await(5, TimeUnit.SECONDS));

            // Fill the bounded queue (capacity clamped to 1024) while the single worker is blocked.
            for (int i = 0; i < 1200; i++) {
                dispatcher.dispatch("t/flood/" + i, "x".getBytes(StandardCharsets.UTF_8), 0, targets);
            }
            assertTrue(dispatcher.queueSize() > 0);
            assertTrue(dispatcher.droppedCount() > 0);

            releaseBlock.countDown();
            long deadline = System.currentTimeMillis() + 5_000L;
            while (dispatcher.dispatchedCount() < 1025 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10L);
            }
            assertTrue(dispatcher.dispatchedCount() >= 1025);
        }
    }

    private static final class InMemoryQos2Store implements Qos2InflightStore {
        private final Map<String, Map<Integer, Qos2OutboundInflightMessage>> outbound = new ConcurrentHashMap<>();
        private final Map<String, Map<Integer, Qos2InboundInflightMessage>> inbound = new ConcurrentHashMap<>();

        @Override
        public void saveOutbound(String clientId, Qos2OutboundInflightMessage message) {
            outbound.computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>()).put(message.packetId(), message);
        }

        @Override
        public void removeOutbound(String clientId, int packetId) {
            Map<Integer, Qos2OutboundInflightMessage> map = outbound.get(clientId);
            if (map != null) {
                map.remove(packetId);
            }
        }

        @Override
        public void removeOutboundClient(String clientId) {
            outbound.remove(clientId);
        }

        @Override
        public List<Qos2OutboundInflightMessage> listOutbound(String clientId) {
            Map<Integer, Qos2OutboundInflightMessage> map = outbound.get(clientId);
            return map == null ? List.of() : new ArrayList<>(map.values());
        }

        @Override
        public int maxOutboundPacketId(String clientId) {
            Map<Integer, Qos2OutboundInflightMessage> map = outbound.get(clientId);
            return map == null ? 0 : map.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        }

        @Override
        public void saveInbound(String clientId, Qos2InboundInflightMessage message) {
            inbound.computeIfAbsent(clientId, ignored -> new ConcurrentHashMap<>()).put(message.packetId(), message);
        }

        @Override
        public void removeInbound(String clientId, int packetId) {
            Map<Integer, Qos2InboundInflightMessage> map = inbound.get(clientId);
            if (map != null) {
                map.remove(packetId);
            }
        }

        @Override
        public void removeInboundClient(String clientId) {
            inbound.remove(clientId);
        }

        @Override
        public Optional<Qos2InboundInflightMessage> getInbound(String clientId, int packetId) {
            Map<Integer, Qos2InboundInflightMessage> map = inbound.get(clientId);
            return map == null ? Optional.empty() : Optional.ofNullable(map.get(packetId));
        }

        @Override
        public List<Qos2InboundInflightMessage> listInbound(String clientId) {
            Map<Integer, Qos2InboundInflightMessage> map = inbound.get(clientId);
            return map == null ? List.of() : new ArrayList<>(map.values());
        }
    }
}
