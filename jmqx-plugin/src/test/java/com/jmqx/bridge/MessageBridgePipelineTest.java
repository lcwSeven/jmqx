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

package com.jmqx.bridge;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageBridgePipelineTest {

    @Test
    void shouldFilterTopicsAcrossExactAndWildcardPatterns() {
        List<String> forwarded = new CopyOnWriteArrayList<>();
        AtomicInteger closed = new AtomicInteger();
        MessageBridge delegate = new MessageBridge() {
            @Override
            public void publish(BridgeMessage message) {
                forwarded.add(message.topic());
            }

            @Override
            public void close() {
                closed.incrementAndGet();
            }
        };

        FilteredMessageBridge filtered = new FilteredMessageBridge(
            delegate,
            List.of("exact/topic", "sensors/+/temp", "alerts/#")
        );
        filtered.publish(null);
        filtered.publish(msg("   "));
        filtered.publish(msg("exact/topic"));
        filtered.publish(msg("sensors/room1/temp"));
        filtered.publish(msg("sensors/room1/humidity"));
        filtered.publish(msg("alerts/fire/zone1"));
        filtered.publish(msg("alerts"));
        filtered.publish(msg("other/topic"));
        filtered.close();

        assertEquals(
            List.of("exact/topic", "sensors/room1/temp", "alerts/fire/zone1", "alerts"),
            forwarded
        );
        assertEquals(1, closed.get());
    }

    @Test
    void shouldIsolateFailuresInMultiAndAsyncBridges() throws Exception {
        AtomicInteger okCount = new AtomicInteger();
        AtomicInteger closeCount = new AtomicInteger();
        MessageBridge failing = new MessageBridge() {
            @Override
            public void publish(BridgeMessage message) {
                throw new IllegalStateException("downstream failure");
            }

            @Override
            public void close() {
                throw new IllegalStateException("close failure");
            }
        };
        MessageBridge healthy = new MessageBridge() {
            @Override
            public void publish(BridgeMessage message) {
                okCount.incrementAndGet();
            }

            @Override
            public void close() {
                closeCount.incrementAndGet();
            }
        };

        MultiMessageBridge multi = new MultiMessageBridge(List.of(failing, healthy));
        multi.publish(msg("sensors/1"));
        multi.close();
        assertEquals(1, okCount.get());
        assertEquals(1, closeCount.get());

        CountDownLatch delivered = new CountDownLatch(2);
        AtomicInteger asyncClosed = new AtomicInteger();
        AtomicInteger attempts = new AtomicInteger();
        AsyncMessageBridge asyncBridge = new AsyncMessageBridge(new MessageBridge() {
            @Override
            public void publish(BridgeMessage message) {
                int n = attempts.incrementAndGet();
                delivered.countDown();
                if (n == 1) {
                    throw new RuntimeException("transient failure");
                }
            }

            @Override
            public void close() {
                asyncClosed.incrementAndGet();
            }
        }, 16, 1);

        asyncBridge.publish(msg("a/1"));
        asyncBridge.publish(msg("a/2"));
        assertTrue(delivered.await(3, TimeUnit.SECONDS));
        asyncBridge.close();
        asyncBridge.publish(msg("a/after-close"));
        asyncBridge.close();
        assertEquals(2, attempts.get());
        assertEquals(1, asyncClosed.get());
    }

    @Test
    void shouldReplaceAndCloseReloadableBridgeAndHandleFactoryNoopCases() {
        AtomicInteger firstClosed = new AtomicInteger();
        AtomicInteger secondClosed = new AtomicInteger();
        List<String> received = new CopyOnWriteArrayList<>();

        MessageBridge first = new MessageBridge() {
            @Override
            public void publish(BridgeMessage message) {
                received.add("first:" + message.topic());
            }

            @Override
            public void close() {
                firstClosed.incrementAndGet();
            }
        };
        MessageBridge second = new MessageBridge() {
            @Override
            public void publish(BridgeMessage message) {
                received.add("second:" + message.topic());
            }

            @Override
            public void close() {
                secondClosed.incrementAndGet();
            }
        };

        ReloadableMessageBridge reloadable = new ReloadableMessageBridge(first);
        reloadable.publish(msg("t1"));
        reloadable.setDelegate(second);
        reloadable.publish(msg("t2"));
        reloadable.setDelegate(null);
        reloadable.publish(msg("t3"));
        reloadable.close();

        assertEquals(List.of("first:t1", "second:t2"), received);
        assertEquals(1, firstClosed.get());
        assertEquals(1, secondClosed.get());

        assertSame(MessageBridge.NOOP, MessageBridgeFactory.create(null));
        BridgeProperties disabled = new BridgeProperties();
        disabled.setEnabled(false);
        assertSame(MessageBridge.NOOP, MessageBridgeFactory.create(disabled));

        BridgeProperties emptyTypes = new BridgeProperties();
        emptyTypes.setEnabled(true);
        emptyTypes.setTypes("  ");
        assertSame(MessageBridge.NOOP, MessageBridgeFactory.create(emptyTypes));

        BridgeProperties unknown = new BridgeProperties();
        unknown.setEnabled(true);
        unknown.setTypes("unknown_sink");
        assertSame(MessageBridge.NOOP, MessageBridgeFactory.create(unknown));
    }

    private static BridgeMessage msg(String topic) {
        return new BridgeMessage("c1", topic, "{}".getBytes(StandardCharsets.UTF_8), 0, false, 1L);
    }
}
