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

package com.jmqx.store.retained;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetainedTopicIndexTest {

    @Test
    void shouldNotMatchLeadingWildcardsAgainstDollarPrefixedTopics() {
        RetainedTopicIndex index = new RetainedTopicIndex();
        index.add("$SYS/broker/status");
        index.add("device/1/status");
        index.add("device/2/temperature");

        // MQTT-4.7.2-1: a leading '#' or '+' skips the reserved tree ...
        assertEquals(List.of("device/1/status", "device/2/temperature"), sorted(index.findMatchingTopics("#")));
        assertEquals(List.of("device/1/status"), sorted(index.findMatchingTopics("+/1/status")));
        assertTrue(index.findMatchingTopics("+/#").stream().noneMatch(topic -> topic.startsWith("$")));
        // ... while an explicit filter on it still works.
        assertEquals(List.of("$SYS/broker/status"), index.findMatchingTopics("$SYS/#"));
        assertEquals(List.of("$SYS/broker/status"), index.findMatchingTopics("$SYS/+/status"));
        // Wildcards below the first level are unaffected ('#' also matches the parent level).
        assertEquals(List.of("device/1/status", "device/2/temperature"), index.findMatchingTopics("device/#"));
    }

    private static List<String> sorted(List<String> topics) {
        return topics.stream().sorted().toList();
    }
}
