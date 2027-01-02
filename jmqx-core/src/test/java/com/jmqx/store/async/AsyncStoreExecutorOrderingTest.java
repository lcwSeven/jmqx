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

import com.jmqx.store.qos.Qos1InflightMessage;
import com.jmqx.store.qos.Qos1InflightStore;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Per-key affinity of {@link AsyncStoreExecutor}: writes of one client keep their submission order, and a
 * follow-up queued for the same client runs after them.
 */
class AsyncStoreExecutorOrderingTest {

    @Test
    void shouldRunAllTasksOfOneKeyInSubmissionOrderAcrossManyKeys() throws Exception {
        AsyncStoreExecutor executor = new AsyncStoreExecutor("order-test", 4096, 4, 0);
        try {
            int keys = 16;
            int perKey = 400;
            List<List<Integer>> seen = new ArrayList<>();
            for (int i = 0; i < keys; i++) {
                seen.add(new CopyOnWriteArrayList<>());
            }
            // Keep the workers busy so that most tasks really queue up instead of running inline.
            CountDownLatch release = new CountDownLatch(1);
            for (int i = 0; i < 4; i++) {
                executor.submit(() -> {
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            int accepted = 0;
            for (int n = 0; n < perKey; n++) {
                for (int k = 0; k < keys; k++) {
                    String key = "client-" + k;
                    int value = n;
                    List<Integer> sink = seen.get(k);
                    if (executor.submit(key, () -> sink.add(value))) {
                        accepted++;
                    }
                }
            }
            release.countDown();
            executor.close();
            assertEquals(keys * perKey, accepted, "every keyed write must fit into the queue");

            for (int k = 0; k < keys; k++) {
                List<Integer> expected = new ArrayList<>(perKey);
                for (int n = 0; n < perKey; n++) {
                    expected.add(n);
                }
                assertEquals(expected, seen.get(k), "writes of client-" + k + " were reordered");
            }
        } finally {
            executor.close();
        }
    }

    @Test
    void shouldRunFollowUpAfterThePendingWritesOfTheSameClient() {
        List<String> events = new CopyOnWriteArrayList<>();
        AtomicInteger saved = new AtomicInteger();
        Qos1InflightStore delegate = new RecordingQos1Store(saved, events);
        SharedAsyncStoreExecutor shared = new SharedAsyncStoreExecutor("order-test", 1024, 3, 0);
        AsyncQos1InflightStore store = new AsyncQos1InflightStore(delegate, shared);
        try {
            for (int i = 1; i <= 200; i++) {
                store.save("c1", new Qos1InflightMessage(i, "t", new byte[0], 0L, 0));
            }
            store.runAfterPendingWrites("c1", () -> {
                events.add("follow-up@" + saved.get());
            });
            shared.close();

            assertEquals(201, events.size());
            assertEquals("follow-up@200", events.get(events.size() - 1), "follow-up must run after every pending save of c1");
        } finally {
            shared.close();
        }
    }

    @Test
    void shouldNotRunFollowUpOnceTheExecutorIsClosed() {
        AtomicInteger saved = new AtomicInteger();
        Qos1InflightStore delegate = new RecordingQos1Store(saved, new CopyOnWriteArrayList<>());
        SharedAsyncStoreExecutor shared = new SharedAsyncStoreExecutor("order-test", 1024, 1, 0);
        AsyncQos1InflightStore store = new AsyncQos1InflightStore(delegate, shared);
        store.save("c1", new Qos1InflightMessage(1, "t", new byte[0], 0L, 0));
        shared.close();
        assertEquals(1, saved.get(), "a queued write is drained by close()");

        store.runAfterPendingWrites("c1", saved::incrementAndGet);
        assertEquals(1, saved.get(), "nothing may be queued onto a closed executor");
        assertTrue(shared.isClosed());
    }

    private static final class RecordingQos1Store implements Qos1InflightStore {
        private final AtomicInteger saved;
        private final List<String> events;

        RecordingQos1Store(AtomicInteger saved, List<String> events) {
            this.saved = saved;
            this.events = events;
        }

        @Override
        public void save(String clientId, Qos1InflightMessage message) {
            saved.incrementAndGet();
            events.add("save");
        }

        @Override
        public void remove(String clientId, int packetId) {
            events.add("remove");
        }

        @Override
        public void removeClient(String clientId) {
            events.add("removeClient");
        }

        @Override
        public List<Qos1InflightMessage> listByClient(String clientId) {
            return List.of();
        }

        @Override
        public int maxPacketId(String clientId) {
            return 0;
        }
    }
}
