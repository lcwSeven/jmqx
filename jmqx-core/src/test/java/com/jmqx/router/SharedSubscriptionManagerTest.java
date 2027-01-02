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

package com.jmqx.router;

import com.jmqx.session.ClientSession;
import com.jmqx.session.LocalSessionRegistry;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedSubscriptionManagerTest {

    @Test
    void shouldRoundRobinAcrossActiveCandidatesAndEnforceCapacity() {
        SharedSubscriptionManager manager = new SharedSubscriptionManager(2, 3);
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        EmbeddedChannel ch1 = new EmbeddedChannel();
        EmbeddedChannel ch2 = new EmbeddedChannel();
        try {
            sessions.register(session("c1", ch1));
            sessions.register(session("c2", ch2));

            assertTrue(manager.register("grp", "c1"));
            assertTrue(manager.register("grp", "c2"));
            assertFalse(manager.register("grp", "c3"));
            assertEquals(List.of("c1", "c2"), manager.listGroupMembers("grp"));

            Map<String, Integer> counts = new HashMap<>();
            Set<String> candidates = Set.of("c1", "c2");
            for (int i = 0; i < 6; i++) {
                String selected = manager.selectSubscriber("grp", candidates, sessions);
                counts.merge(selected, 1, Integer::sum);
            }
            assertEquals(3, counts.get("c1"));
            assertEquals(3, counts.get("c2"));

            ch1.close();
            assertEquals("c2", manager.selectSubscriber("grp", candidates, sessions));
            assertEquals("c2", manager.selectSubscriber("grp", candidates, sessions));
        } finally {
            ch1.close();
            ch2.close();
        }
    }

    @Test
    void shouldEvictSlowUnwritableConsumerAfterStrikeThreshold() {
        SharedSubscriptionManager manager = new SharedSubscriptionManager(10, 2);
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        EmbeddedChannel slowChannel = new EmbeddedChannel() {
            @Override
            public boolean isWritable() {
                return false;
            }
        };
        try {
            sessions.register(session("slow", slowChannel));
            assertTrue(manager.register("grp", "slow"));

            assertNull(manager.selectSubscriber("grp", Set.of("slow"), sessions));
            assertEquals(List.of("slow"), manager.listGroupMembers("grp"));
            assertTrue(slowChannel.isActive());

            // Second strike triggers eviction & close
            assertNull(manager.selectSubscriber("grp", Set.of("slow"), sessions));
            assertTrue(manager.listGroupMembers("grp").isEmpty());
            assertFalse(slowChannel.isActive());
        } finally {
            slowChannel.close();
        }
    }

    @Test
    void shouldHandleConcurrentRegisterUnregisterAndSelect() throws Exception {
        SharedSubscriptionManager manager = new SharedSubscriptionManager(100, 3);
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        EmbeddedChannel[] channels = new EmbeddedChannel[8];
        for (int i = 0; i < channels.length; i++) {
            channels[i] = new EmbeddedChannel();
            sessions.register(session("c" + i, channels[i]));
            manager.register("grp", "c" + i);
        }

        Set<String> allCandidates = Set.of("c0", "c1", "c2", "c3", "c4", "c5", "c6", "c7");
        AtomicBoolean failed = new AtomicBoolean(false);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(4);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int t = 0; t < 2; t++) {
                pool.execute(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < 2000; i++) {
                            manager.selectSubscriber("grp", allCandidates, sessions);
                        }
                    } catch (Throwable throwable) {
                        failed.set(true);
                    } finally {
                        done.countDown();
                    }
                });
            }
            for (int t = 0; t < 2; t++) {
                int id = t;
                pool.execute(() -> {
                    try {
                        start.await();
                        String clientId = "dyn-" + id;
                        for (int i = 0; i < 500; i++) {
                            manager.register("grp", clientId);
                            manager.unregister("grp", clientId);
                        }
                    } catch (Throwable throwable) {
                        failed.set(true);
                    } finally {
                        done.countDown();
                    }
                });
            }
            start.countDown();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertFalse(failed.get());
        } finally {
            pool.shutdownNow();
            for (EmbeddedChannel ch : channels) {
                ch.close();
            }
        }
    }

    private static ClientSession session(String clientId, EmbeddedChannel channel) {
        return new ClientSession(clientId, channel, "mqtt", true, 0L, clientId, "127.0.0.1", 60, false, Instant.now());
    }
}
