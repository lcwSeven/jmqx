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

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalSubscriptionRegistryTest {
    @Test
    void shouldMatchDirectAndSharedSubscribersSeparately() {
        LocalSubscriptionRegistry registry = new LocalSubscriptionRegistry();

        assertTrue(registry.subscribeAndCheckFirst("client-a", "sensor/+/status", 1));
        assertTrue(registry.subscribeAndCheckFirst("client-b", "$share/group-1/sensor/+/status", 1));
        assertFalse(registry.subscribeAndCheckFirst("client-c", "$share/group-1/sensor/+/status", 1));
        assertTrue(registry.subscribeAndCheckFirst("client-d", "$share/group-2/sensor/+/status", 1));

        SubscriptionMatchResult matchResult = registry.findSubscriptionMatch("sensor/device-1/status");

        assertEquals(Set.of("client-a"), matchResult.getDirectSubscribers());
        assertEquals(Set.of("client-b", "client-c"), matchResult.getSharedSubscribersByGroup().get("group-1"));
        assertEquals(Set.of("client-d"), matchResult.getSharedSubscribersByGroup().get("group-2"));
    }

    @Test
    void shouldNotMatchLeadingWildcardsAgainstDollarPrefixedTopics() {
        LocalSubscriptionRegistry registry = new LocalSubscriptionRegistry();
        registry.subscribeAndCheckFirst("hash", "#", 0);
        registry.subscribeAndCheckFirst("plus", "+/status", 0);
        registry.subscribeAndCheckFirst("sys", "$SYS/#", 0);

        // MQTT-4.7.2-1: the leading wildcards skip the reserved tree, the explicit filter does not.
        Set<String> direct = new LinkedHashSet<>();
        Map<String, Set<String>> shared = new HashMap<>();
        registry.collectSubscriptionMatch("$SYS/broker/status", direct, shared);
        assertEquals(Set.of("sys"), direct);
        Set<String> ordinary = new LinkedHashSet<>();
        registry.collectSubscriptionMatch("device/status", ordinary, shared);
        assertEquals(Set.of("hash", "plus"), ordinary);

        registry.unsubscribeAndCheckLast("hash", "#");
        assertFalse(registry.hasMatch("$OTHER/status"), "'+' at the first level must not match $-topics");
        assertTrue(registry.hasMatch("$SYS/broker/x"));
    }

    @Test
    void shouldTrackFirstAndLastSubscriptionForBatchUnsubscribe() {
        LocalSubscriptionRegistry registry = new LocalSubscriptionRegistry();

        assertTrue(registry.subscribeAndCheckFirst("client-a", "sensor/temp", 1));
        assertFalse(registry.subscribeAndCheckFirst("client-b", "sensor/temp", 1));
        assertTrue(registry.subscribeAndCheckFirst("client-a", "sensor/humidity", 1));

        Set<String> lastTopics = registry.unsubscribeBatchAndCollectLast(
            "client-a",
            List.of("sensor/temp", "sensor/humidity")
        );

        assertEquals(Set.of("sensor/humidity"), lastTopics);
        assertEquals(Map.of(), registry.findSubscriptions("client-a"));

        SubscriptionMatchResult temperatureMatch = registry.findSubscriptionMatch("sensor/temp");
        SubscriptionMatchResult humidityMatch = registry.findSubscriptionMatch("sensor/humidity");

        assertEquals(Set.of("client-b"), temperatureMatch.getDirectSubscribers());
        assertTrue(humidityMatch.getDirectSubscribers().isEmpty());
    }

    @Test
    void shouldPromoteAndDemoteExactSingleSubscriberBucketsAndSkipWildcardTier() {
        LocalSubscriptionRegistry registry = new LocalSubscriptionRegistry();
        String topic = "device/dev-001/cmd";

        assertFalse(registry.hasMatch(topic));
        assertTrue(registry.subscribeAndCheckFirst("dev-1", topic, 0));
        assertTrue(registry.hasMatch(topic));
        assertFalse(registry.hasMatch("device/dev-002/cmd"));
        assertEquals(Set.of("dev-1"), registry.findSubscriptionMatch(topic).getDirectSubscribers());

        // Promote single String -> Set
        assertFalse(registry.subscribeAndCheckFirst("dev-2", topic, 0));
        assertEquals(Set.of("dev-1", "dev-2"), registry.findSubscriptionMatch(topic).getDirectSubscribers());

        // Add exact shared subscriber on the same topic
        assertTrue(registry.subscribeAndCheckFirst("worker-1", "$share/g1/" + topic, 1));
        SubscriptionMatchResult mixed = registry.findSubscriptionMatch(topic);
        assertEquals(Set.of("dev-1", "dev-2"), mixed.getDirectSubscribers());
        assertEquals(Set.of("worker-1"), mixed.getSharedSubscribersByGroup().get("g1"));

        // Demote Set -> String -> empty
        assertFalse(registry.unsubscribeAndCheckLast("dev-1", topic));
        assertEquals(Set.of("dev-2"), registry.findSubscriptionMatch(topic).getDirectSubscribers());
        assertTrue(registry.unsubscribeAndCheckLast("dev-2", topic));
        assertTrue(registry.hasMatch(topic)); // shared subscriber still exists
        assertTrue(registry.unsubscribeAndCheckLast("worker-1", "$share/g1/" + topic));
        assertFalse(registry.hasMatch(topic));
    }

    @Test
    void shouldCollectExactAndWildcardMatchesIntoReusableBuffers() {
        LocalSubscriptionRegistry registry = new LocalSubscriptionRegistry();

        registry.subscribeAndCheckFirst("exact-client", "factory/line1/temp", 0);
        registry.subscribeAndCheckFirst("plus-client", "factory/+/temp", 0);
        registry.subscribeAndCheckFirst("hash-client", "factory/#", 0);
        registry.subscribeAndCheckFirst("shared-exact", "$share/sg/factory/line1/temp", 0);
        registry.subscribeAndCheckFirst("shared-wild", "$share/sg/factory/+/#", 0);

        Set<String> directOut = new LinkedHashSet<>();
        Map<String, Set<String>> sharedOut = new HashMap<>();

        registry.collectSubscriptionMatch("factory/line1/temp", directOut, sharedOut);
        assertEquals(Set.of("exact-client", "plus-client", "hash-client"), directOut);
        assertEquals(Set.of("shared-exact", "shared-wild"), sharedOut.get("sg"));

        assertTrue(registry.hasMatch("factory/line1/temp"));
        assertTrue(registry.hasMatch("factory/line9/pressure"));
        assertFalse(registry.hasMatch("other/topic"));

        Set<String> removedLast = registry.removeClientAndCollectLastTopics("hash-client");
        assertEquals(Set.of("factory/#"), removedLast);

        directOut.clear();
        sharedOut.clear();
        registry.collectSubscriptionMatch("factory/line1/temp", directOut, sharedOut);
        assertEquals(Set.of("exact-client", "plus-client"), directOut);
    }
}
