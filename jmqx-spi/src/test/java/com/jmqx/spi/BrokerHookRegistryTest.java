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

package com.jmqx.spi;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerHookRegistryTest {

    @Test
    void shouldRespectOrderingAndIsolateHookFailures() {
        BrokerHookRegistry registry = BrokerHookRegistry.empty();
        assertTrue(registry.isEmpty());

        List<String> trace = new ArrayList<>();
        AtomicInteger closedCount = new AtomicInteger();

        BrokerLifecycleHook late = new BrokerLifecycleHook() {
            @Override
            public String name() {
                return "late";
            }

            @Override
            public int order() {
                return 10;
            }

            @Override
            public void onClientConnected(ClientConnectedEvent event) {
                trace.add("late:connect:" + event.clientId());
            }

            @Override
            public void onMessagePublished(MessagePublishedEvent event) {
                trace.add("late:pub:" + event.topic());
            }

            @Override
            public void onClientDisconnected(ClientDisconnectedEvent event) {
                trace.add("late:disconnect:" + event.graceful());
            }

            @Override
            public void close() {
                closedCount.incrementAndGet();
            }
        };

        BrokerLifecycleHook failing = new BrokerLifecycleHook() {
            @Override
            public String name() {
                return "failing";
            }

            @Override
            public int order() {
                return 0;
            }

            @Override
            public void onClientConnected(ClientConnectedEvent event) {
                trace.add("failing:connect");
                throw new IllegalStateException("boom");
            }

            @Override
            public void onMessagePublished(MessagePublishedEvent event) {
                trace.add("failing:pub");
                throw new IllegalStateException("boom");
            }

            @Override
            public void onClientDisconnected(ClientDisconnectedEvent event) {
                trace.add("failing:disconnect");
                throw new IllegalStateException("boom");
            }

            @Override
            public void close() {
                closedCount.incrementAndGet();
                throw new IllegalStateException("close-boom");
            }
        };

        BrokerLifecycleHook early = new BrokerLifecycleHook() {
            @Override
            public String name() {
                return "early";
            }

            @Override
            public int order() {
                return -5;
            }

            @Override
            public void onClientConnected(ClientConnectedEvent event) {
                trace.add("early:connect");
            }

            @Override
            public void onMessagePublished(MessagePublishedEvent event) {
                trace.add("early:pub");
            }

            @Override
            public void onClientDisconnected(ClientDisconnectedEvent event) {
                trace.add("early:disconnect");
            }

            @Override
            public void close() {
                closedCount.incrementAndGet();
            }
        };

        registry.register(late);
        registry.register(failing);
        registry.register(early);
        assertFalse(registry.isEmpty());
        assertEquals(List.of("early", "failing", "late"), registry.hooks().stream().map(BrokerLifecycleHook::name).toList());

        byte[] payload = "hi".getBytes(StandardCharsets.UTF_8);
        MessagePublishedEvent pubEvent = new MessagePublishedEvent("c1", "u1", "t/1", payload, 1, false, 100L);
        payload[0] = 'X';
        assertArrayEquals("hi".getBytes(StandardCharsets.UTF_8), pubEvent.payload());

        registry.fireClientConnected(new ClientConnectedEvent("c1", "u1", "127.0.0.1", "mqtt", "MQTT_5", true, 60, 100L));
        registry.fireMessagePublished(pubEvent);
        registry.fireClientDisconnected(new ClientDisconnectedEvent("c1", "u1", "127.0.0.1", "mqtt", true, true, 200L));

        assertEquals(
            List.of(
                "early:connect", "failing:connect", "late:connect:c1",
                "early:pub", "failing:pub", "late:pub:t/1",
                "early:disconnect", "failing:disconnect", "late:disconnect:true"
            ),
            trace
        );

        assertTrue(registry.unregister(early));
        assertEquals(2, registry.hooks().size());

        registry.close();
        assertEquals(2, closedCount.get());
    }
}
