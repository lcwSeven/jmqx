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

package com.jmqx.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class SharedSubscriptionTest {
    @Test
    void shouldParseSharedSubscriptionFilter() {
        SharedSubscription.Parsed parsed = SharedSubscription.parse("$share/group-a/sensor/+/status");

        assertNotNull(parsed);
        assertEquals("group-a", parsed.group());
        assertEquals("sensor/+/status", parsed.topicFilter());
    }

    @Test
    void shouldRejectInvalidSharedSubscriptionFilter() {
        assertNull(SharedSubscription.parse("sensor/+/status"));
        assertNull(SharedSubscription.parse("$share//sensor/+/status"));
        assertNull(SharedSubscription.parse("$share/group-a/"));
    }

    @Test
    void shouldNormalizeToRealTopicFilter() {
        assertEquals(
            "sensor/+/status",
            SharedSubscription.normalizeTopicFilter("$share/group-a/sensor/+/status")
        );
        assertEquals("sensor/+/status", SharedSubscription.normalizeTopicFilter("sensor/+/status"));
    }
}
