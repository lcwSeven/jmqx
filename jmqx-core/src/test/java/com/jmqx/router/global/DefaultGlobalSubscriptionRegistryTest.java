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

package com.jmqx.router.global;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultGlobalSubscriptionRegistryTest {

    @Test
    void shouldKeepShareNamesContainingTheSeparatorApart() {
        DefaultGlobalSubscriptionRegistry registry = new DefaultGlobalSubscriptionRegistry();
        registry.apply(GlobalSubscriptionEvent.register(1L, "node-1", "c", "a|b"));
        registry.apply(GlobalSubscriptionEvent.register(2L, "node-2", "b|c", "a"));

        assertEquals(Set.of("node-1"), registry.match("c").sharedGroupToNodes().get("a|b"));
        assertEquals(Set.of("node-2"), registry.match("b|c").sharedGroupToNodes().get("a"));
        assertEquals(1, registry.match("c").sharedGroupToNodes().size());
        assertEquals(1, registry.match("b|c").sharedGroupToNodes().size());
    }

    @Test
    void shouldNotMatchLeadingWildcardsAgainstDollarPrefixedTopics() {
        DefaultGlobalSubscriptionRegistry registry = new DefaultGlobalSubscriptionRegistry();
        registry.apply(GlobalSubscriptionEvent.register(1L, "hash", "#", null));
        registry.apply(GlobalSubscriptionEvent.register(2L, "plus", "+/status", null));
        registry.apply(GlobalSubscriptionEvent.register(3L, "sys", "$SYS/#", null));

        // MQTT-4.7.2-1
        assertEquals(Set.of("sys"), registry.match("$SYS/broker/status").normalNodes());
        assertEquals(Set.of("hash", "plus"), registry.match("device/status").normalNodes());
        assertEquals(Set.of("hash"), registry.match("device/a/status").normalNodes());
    }

    @Test
    void shouldSupportExactFastPathAndSinglePassWildcardMatchingForNormalAndSharedGroups() {
        DefaultGlobalSubscriptionRegistry registry = new DefaultGlobalSubscriptionRegistry();

        registry.apply(GlobalSubscriptionEvent.register(1L, "node-1", "sensor/room1/temp", null));
        registry.apply(GlobalSubscriptionEvent.register(2L, "node-2", "sensor/+/temp", null));
        registry.apply(GlobalSubscriptionEvent.register(3L, "node-3", "sensor/#", "workers"));
        registry.apply(GlobalSubscriptionEvent.register(4L, "node-4", "sensor/room1/temp", "audit"));
        // Stale logIndex must be ignored idempotently
        registry.apply(GlobalSubscriptionEvent.unregister(2L, "node-2", "sensor/+/temp", null));

        assertEquals(4L, registry.appliedLogIndex());

        GlobalSubscriptionMatch match = registry.match("sensor/room1/temp");
        assertEquals(Set.of("node-1", "node-2"), match.normalNodes());
        assertEquals(Set.of("node-3"), match.sharedGroupToNodes().get("workers"));
        assertEquals(Set.of("node-4"), match.sharedGroupToNodes().get("audit"));

        Map<String, Set<String>> snapshot = registry.snapshotNodeToTopicKeys();
        assertTrue(snapshot.containsKey("node-1"));
        assertTrue(snapshot.containsKey("node-3"));

        registry.apply(GlobalSubscriptionEvent.unregister(5L, "node-2", "sensor/+/temp", null));
        registry.apply(GlobalSubscriptionEvent.unregister(6L, "node-3", "sensor/#", "workers"));
        GlobalSubscriptionMatch afterUnreg = registry.match("sensor/room1/temp");
        assertEquals(Set.of("node-1"), afterUnreg.normalNodes());
        assertTrue(afterUnreg.sharedGroupToNodes().containsKey("audit"));
        assertEquals(1, afterUnreg.sharedGroupToNodes().size());

        registry.clear();
        assertEquals(0L, registry.appliedLogIndex());
        assertTrue(registry.match("sensor/room1/temp").normalNodes().isEmpty());
    }
}
