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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopicMatcherTest {
    @Test
    void shouldDetectWildcards() {
        assertFalse(TopicMatcher.hasWildcard("sensor/temp"));
        assertFalse(TopicMatcher.hasWildcard(""));
        assertFalse(TopicMatcher.hasWildcard(null));
        assertTrue(TopicMatcher.hasWildcard("sensor/+/status"));
        assertTrue(TopicMatcher.hasWildcard("sensor/#"));
        assertTrue(TopicMatcher.hasWildcard("#"));
    }

    @Test
    void shouldNotMatchLeadingWildcardsAgainstDollarPrefixedTopics() {
        // MQTT-4.7.2-1
        assertFalse(TopicMatcher.matches("#", "$SYS/broker/uptime"));
        assertFalse(TopicMatcher.matches("+/broker/uptime", "$SYS/broker/uptime"));
        assertFalse(TopicMatcher.matches("+/#", "$SYS/broker/uptime"));
        assertFalse(TopicMatcher.matches("#", "$"));

        // Explicit filters on the reserved tree keep working ...
        assertTrue(TopicMatcher.matches("$SYS/#", "$SYS/broker/uptime"));
        assertTrue(TopicMatcher.matches("$SYS/+/uptime", "$SYS/broker/uptime"));
        assertTrue(TopicMatcher.matches("$SYS/#", "$SYS"));
        // ... as do wildcards below the first level and ordinary topics.
        assertTrue(TopicMatcher.matches("a/+/c", "a/$b/c"));
        assertTrue(TopicMatcher.matches("a/#", "a/$b"));
        assertTrue(TopicMatcher.matches("#", "sensor/temp"));
        assertTrue(TopicMatcher.matches("+/broker/uptime", "sensor/broker/uptime"));
    }

    @Test
    void shouldMatchExactTopic() {
        assertTrue(TopicMatcher.matches("sensor/temp", "sensor/temp"));
        assertFalse(TopicMatcher.matches("sensor/temp", "sensor/humidity"));
        assertTrue(TopicMatcher.matches("/", "/"));
        assertFalse(TopicMatcher.matches("/", "/a"));
    }

    @Test
    void shouldMatchSingleLevelWildcard() {
        assertTrue(TopicMatcher.matches("sensor/+/status", "sensor/device-1/status"));
        assertFalse(TopicMatcher.matches("sensor/+/status", "sensor/device-1/data"));
        assertTrue(TopicMatcher.matches("a/+", "a/"));
        assertFalse(TopicMatcher.matches("a/+", "a"));
        assertTrue(TopicMatcher.matches("/+", "/a"));
        assertTrue(TopicMatcher.matches("/+", "/"));
    }

    @Test
    void shouldMatchMultiLevelWildcard() {
        assertTrue(TopicMatcher.matches("#", "sensor"));
        assertTrue(TopicMatcher.matches("#", "a/b/c"));
        assertTrue(TopicMatcher.matches("#", ""));
        assertTrue(TopicMatcher.matches("sensor/#", "sensor"));
        assertTrue(TopicMatcher.matches("sensor/#", "sensor/"));
        assertTrue(TopicMatcher.matches("sensor/#", "sensor/device-1/status"));
        assertFalse(TopicMatcher.matches("sensor/#", "system/device-1/status"));
        assertFalse(TopicMatcher.matches("sensor/#/status", "sensor/a/status"));
    }

    @Test
    void shouldRejectWhenTopicIsShorterOrLongerThanFilter() {
        assertFalse(TopicMatcher.matches("sensor/+/status", "sensor/device-1"));
        assertFalse(TopicMatcher.matches("sensor/+", "sensor/device-1/extra"));
    }
}
