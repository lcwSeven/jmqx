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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.StampedLock;

/**
 * Lightweight in-memory prefix index trie for retained topics.
 * Indexes only topic strings (without caching payloads), replacing full RocksDB scans on wildcard subscriptions with targeted trie lookups.
 */
public final class RetainedTopicIndex {
    private static final int MAX_LEVEL_SEGMENTS = 128;

    private final StampedLock lock = new StampedLock();
    private final Node root = new Node();

    public void add(String topic) {
        if (topic == null || topic.isBlank()) {
            return;
        }
        long stamp = lock.writeLock();
        try {
            Node current = root;
            int start = 0;
            int len = topic.length();
            while (true) {
                int slash = topic.indexOf('/', start);
                String segment = slash < 0 ? topic.substring(start) : topic.substring(start, slash);
                current = current.getOrCreateChild(segment);
                if (slash < 0) {
                    current.fullTopic = topic;
                    return;
                }
                start = slash + 1;
                if (start > len) {
                    current.fullTopic = topic;
                    return;
                }
            }
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    public void remove(String topic) {
        if (topic == null || topic.isBlank()) {
            return;
        }
        long stamp = lock.writeLock();
        try {
            removeRecursive(root, topic, 0);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    public void clear() {
        long stamp = lock.writeLock();
        try {
            root.children = null;
            root.fullTopic = null;
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    public List<String> findMatchingTopics(String topicFilter) {
        if (topicFilter == null || topicFilter.isBlank()) {
            return List.of();
        }
        String[] filterSegments = splitSegments(topicFilter);
        List<String> result = new ArrayList<>();
        long stamp = lock.readLock();
        try {
            collectMatching(root, filterSegments, 0, result);
        } finally {
            lock.unlockRead(stamp);
        }
        return result;
    }

    private boolean removeRecursive(Node node, String topic, int start) {
        int slash = topic.indexOf('/', start);
        String segment = slash < 0 ? topic.substring(start) : topic.substring(start, slash);
        if (node.children == null) {
            return false;
        }
        Node child = node.children.get(segment);
        if (child == null) {
            return false;
        }
        if (slash < 0) {
            child.fullTopic = null;
        } else {
            removeRecursive(child, topic, slash + 1);
        }
        if (child.isEmpty()) {
            node.children.remove(segment);
            if (node.children.isEmpty()) {
                node.children = null;
            }
        }
        return true;
    }

    private void collectMatching(Node node, String[] filterSegments, int index, List<String> out) {
        if (node == null) {
            return;
        }
        if (index >= filterSegments.length) {
            if (node.fullTopic != null) {
                out.add(node.fullTopic);
            }
            return;
        }
        String seg = filterSegments[index];
        if ("#".equals(seg) && index > 0) {
            collectAll(node, out);
            return;
        }
        if (node.children == null) {
            return;
        }
        boolean nextIsHash = index + 1 < filterSegments.length && "#".equals(filterSegments[index + 1]);
        if ("#".equals(seg) || "+".equals(seg)) {
            boolean reservedRootLevel = index == 0;
            for (Map.Entry<String, Node> entry : node.children.entrySet()) {
                // MQTT-4.7.2-1: a leading '#' or '+' never matches a topic that starts with '$'.
                if (reservedRootLevel && entry.getKey().startsWith("$")) {
                    continue;
                }
                if ("#".equals(seg) || nextIsHash) {
                    collectAll(entry.getValue(), out);
                } else {
                    collectMatching(entry.getValue(), filterSegments, index + 1, out);
                }
            }
            return;
        }
        Node exact = node.children.get(seg);
        if (exact != null) {
            if (index + 1 < filterSegments.length && "#".equals(filterSegments[index + 1])) {
                // MQTT rule: sensor/# also matches sensor
                collectAll(exact, out);
            } else {
                collectMatching(exact, filterSegments, index + 1, out);
            }
        }
    }

    private void collectAll(Node node, List<String> out) {
        if (node.fullTopic != null) {
            out.add(node.fullTopic);
        }
        if (node.children == null) {
            return;
        }
        for (Node child : node.children.values()) {
            collectAll(child, out);
        }
    }

    private static String[] splitSegments(String topic) {
        List<String> segments = new ArrayList<>(8);
        int start = 0;
        while (segments.size() < MAX_LEVEL_SEGMENTS) {
            int slash = topic.indexOf('/', start);
            if (slash < 0) {
                segments.add(topic.substring(start));
                break;
            }
            segments.add(topic.substring(start, slash));
            start = slash + 1;
        }
        return segments.toArray(new String[0]);
    }

    private static final class Node {
        private Map<String, Node> children;
        private String fullTopic;

        private Node getOrCreateChild(String segment) {
            if (children == null) {
                children = new HashMap<>(4);
            }
            return children.computeIfAbsent(segment, ignored -> new Node());
        }

        private boolean isEmpty() {
            return fullTopic == null && (children == null || children.isEmpty());
        }
    }
}
