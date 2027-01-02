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
