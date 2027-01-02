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

import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsyncMetadataCommandSubmitterTest {
    private static final Logger LOG = Logger.getLogger(AsyncMetadataCommandSubmitterTest.class.getName());

    @Test
    void shouldCoalesceInFlightUpdatesAndSerializePerKey() throws Exception {
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondCommitted = new CountDownLatch(1);
        List<MetadataCommand> submitted = new CopyOnWriteArrayList<>();

        MetadataCommandGateway gateway = command -> {
            submitted.add(command);
            if (submitted.size() == 1) {
                firstEntered.countDown();
                try {
                    releaseFirst.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return -1L;
                }
            } else {
                secondCommitted.countDown();
            }
            return submitted.size();
        };

        try (AsyncMetadataCommandSubmitter submitter = new AsyncMetadataCommandSubmitter(gateway, 2, 1024, 100L, LOG)) {
            MetadataCommand register = new MetadataCommand("route.subscription", "register", "a/b", null, "node-1");
            MetadataCommand intermediate = new MetadataCommand("route.subscription", "unregister", "a/b", null, "node-1");
            MetadataCommand latest = new MetadataCommand("route.subscription", "register", "a/b", null, "node-1");

            submitter.submitAsync(register, "first");
            assertTrue(firstEntered.await(3, TimeUnit.SECONDS));

            // While the first submit is blocked, enqueue two newer commands for the same coalesce key.
            submitter.submitAsync(intermediate, "second");
            submitter.submitAsync(latest, "third");

            releaseFirst.countDown();
            assertTrue(secondCommitted.await(3, TimeUnit.SECONDS));
            waitUntil(() -> submitter.pendingKeyCount() == 0, 3_000L);

            assertEquals(2, submitted.size());
            assertEquals("register", submitted.get(0).operation());
            assertEquals(latest, submitted.get(1));
            assertEquals(2L, submitter.submittedCount());
            assertEquals(0L, submitter.failedCount());
        }
    }

    @Test
    void shouldRetryFailedCommandAfterBackoffWhenTriggered() throws Exception {
        AtomicBoolean shouldFail = new AtomicBoolean(true);
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch firstFailed = new CountDownLatch(1);
        CountDownLatch retriedSucceeded = new CountDownLatch(1);

        MetadataCommandGateway gateway = command -> {
            int attempt = attempts.incrementAndGet();
            if (shouldFail.get()) {
                firstFailed.countDown();
                return -1L;
            }
            retriedSucceeded.countDown();
            return attempt;
        };

        try (AsyncMetadataCommandSubmitter submitter = new AsyncMetadataCommandSubmitter(gateway, 1, 1024, 100L, LOG)) {
            MetadataCommand retained = new MetadataCommand("retained.message", "upsert", "sensor/1", "0|YWJj", "node-1");
            submitter.submitAsync(retained, "retained");

            assertTrue(firstFailed.await(3, TimeUnit.SECONDS));
            waitUntil(() -> submitter.failedCount() == 1L, 3_000L);
            assertEquals(1, submitter.pendingKeyCount());

            shouldFail.set(false);
            Thread.sleep(130L);
            int enqueued = submitter.triggerDueRetries();
            assertEquals(1, enqueued);

            assertTrue(retriedSucceeded.await(3, TimeUnit.SECONDS));
            waitUntil(() -> submitter.pendingKeyCount() == 0, 3_000L);
            assertEquals(1L, submitter.submittedCount());
        }
    }

    @Test
    void shouldKeepDistinctCoalesceKeysForSessionOperations() {
        MetadataCommand online = new MetadataCommand("session.client", "online", "c1", "1000", "node-1");
        MetadataCommand evict = new MetadataCommand("session.client", "auth_cache_evict", "c1", "u1", "node-1");
        assertNotEquals(
            AsyncMetadataCommandSubmitter.metadataCoalesceKey(online),
            AsyncMetadataCommandSubmitter.metadataCoalesceKey(evict)
        );

        MetadataCommand subReg = new MetadataCommand("route.subscription", "register", "a/b", null, "node-1");
        MetadataCommand subUnreg = new MetadataCommand("route.subscription", "unregister", "a/b", null, "node-1");
        assertEquals(
            AsyncMetadataCommandSubmitter.metadataCoalesceKey(subReg),
            AsyncMetadataCommandSubmitter.metadataCoalesceKey(subUnreg)
        );

        MetadataCommand retainedUpsert = new MetadataCommand("retained.message", "upsert", "a/b", "0|MQ==", "node-1");
        MetadataCommand retainedRemove = new MetadataCommand("retained.message", "remove", "a/b", null, "node-1");
        assertEquals(
            AsyncMetadataCommandSubmitter.metadataCoalesceKey(retainedUpsert),
            AsyncMetadataCommandSubmitter.metadataCoalesceKey(retainedRemove)
        );
    }

    @Test
    void shouldMicroBatchDistinctReadyCommandsViaSubmitBatch() throws Exception {
        CountDownLatch gateEntered = new CountDownLatch(1);
        CountDownLatch releaseGate = new CountDownLatch(1);
        AtomicInteger batchCalls = new AtomicInteger();
        AtomicInteger batchedCommands = new AtomicInteger();

        MetadataCommandGateway gateway = new MetadataCommandGateway() {
            @Override
            public long submit(MetadataCommand command) {
                if ("gate".equals(command.key())) {
                    gateEntered.countDown();
                    try {
                        releaseGate.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return -1L;
                    }
                }
                return 1L;
            }

            @Override
            public long submitBatch(List<MetadataCommand> commands) {
                batchCalls.incrementAndGet();
                batchedCommands.addAndGet(commands.size());
                return batchedCommands.get();
            }
        };

        try (AsyncMetadataCommandSubmitter submitter = new AsyncMetadataCommandSubmitter(gateway, 1, 1024, 100L, LOG)) {
            submitter.submitAsync(new MetadataCommand("route.subscription", "register", "gate", null, "n1"), "gate");
            assertTrue(gateEntered.await(3, TimeUnit.SECONDS));

            for (int i = 0; i < 10; i++) {
                submitter.submitAsync(
                    new MetadataCommand("route.subscription", "register", "t/" + i, null, "n1"),
                    "t-" + i
                );
            }
            releaseGate.countDown();
            waitUntil(() -> submitter.pendingKeyCount() == 0 && submitter.submittedCount() == 11L, 3_000L);

            assertEquals(1, batchCalls.get());
            assertEquals(10, batchedCommands.get());
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10L);
        }
        assertTrue(condition.getAsBoolean(), "condition was not satisfied within timeout");
    }
}
