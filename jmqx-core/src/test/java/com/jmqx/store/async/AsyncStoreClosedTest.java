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

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Once the shared executor is closed, async stores must drop writes instead of running them
 * synchronously: during shutdown the delegate's RocksDB engine is released right afterwards.
 */
class AsyncStoreClosedTest {

    @Test
    void closedExecutorDropsWritesWithoutTouchingTheDelegate() {
        CountingQos1Store delegate = new CountingQos1Store();
        SharedAsyncStoreExecutor executor = new SharedAsyncStoreExecutor("test-store", 1024, 1, 0);
        AsyncQos1InflightStore store = new AsyncQos1InflightStore(delegate, executor);

        Qos1InflightMessage message = new Qos1InflightMessage(1, "t/1", new byte[] {1}, 0L, 0);
        store.save("c-1", message);
        store.remove("c-1", 1);
        store.removeClient("c-1");
        executor.close();
        int before = delegate.calls.get();
        assertEquals(3, before, "submitted writes are drained on close");

        store.save("c-1", message);
        store.remove("c-1", 1);
        store.removeClient("c-1");

        assertEquals(before, delegate.calls.get(), "no delegate call may happen after the executor is closed");
    }

    @Test
    void fullQueueStillFallsBackToTheSynchronousPathWhileRunning() {
        CountingQos1Store delegate = new CountingQos1Store();
        // Capacity is clamped to at least 1024 by the executor; a zero timeout makes offer fail fast when full.
        SharedAsyncStoreExecutor executor = new SharedAsyncStoreExecutor("test-store", 1024, 1, 0) {
            @Override
            boolean submit(Runnable runnable) {
                return false;
            }

            @Override
            boolean submit(String key, Runnable runnable) {
                return false;
            }
        };
        AsyncQos1InflightStore store = new AsyncQos1InflightStore(delegate, executor);

        store.save("c-1", new Qos1InflightMessage(1, "t/1", new byte[] {1}, 0L, 0));

        assertEquals(1, delegate.calls.get());
    }

    private static final class CountingQos1Store implements Qos1InflightStore {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public void save(String clientId, Qos1InflightMessage message) {
            calls.incrementAndGet();
        }

        @Override
        public void remove(String clientId, int packetId) {
            calls.incrementAndGet();
        }

        @Override
        public void removeClient(String clientId) {
            calls.incrementAndGet();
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
