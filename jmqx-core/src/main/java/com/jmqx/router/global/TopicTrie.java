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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Topic filter trie with MQTT wildcard support (+, #) and zero-regex {@code indexOf('/')} traversal.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public class TopicTrie<V> {

    private final GenericTopicTrieNode<V> root = new GenericTopicTrieNode<>();

    public V computeIfAbsent(String topicFilter, Supplier<V> supplier) {
        if (topicFilter == null || topicFilter.isEmpty()) {
            return computeIfAbsent(root, "", 0, supplier);
        }
        return computeIfAbsent(root, topicFilter, 0, supplier);
    }

    public V get(String topicFilter) {
        if (topicFilter == null || topicFilter.isEmpty()) {
            return get(root, "", 0);
        }
        return get(root, topicFilter, 0);
    }

    public void remove(String topicFilter) {
        if (topicFilter == null || topicFilter.isEmpty()) {
            remove(root, "", 0);
            return;
        }
        remove(root, topicFilter, 0);
    }

    public List<V> findMatches(String topic) {
        List<V> result = new ArrayList<>();
        forEachMatch(topic, result::add);
        return result;
    }

    /**
     * Streams matches without allocating intermediate arrays or lists.
     */
    public void forEachMatch(String topic, Consumer<V> consumer) {
        String safe = topic == null ? "" : topic;
        collect(root, safe, 0, consumer);
    }

    public boolean isEmpty() {
        return root.isEmpty();
    }

    public void clear() {
        root.clear();
    }

    private V computeIfAbsent(GenericTopicTrieNode<V> node, String filter, int startIndex, Supplier<V> supplier) {
        int len = filter.length();
        if (startIndex > len) {
            if (node.getTerminalValue() == null) {
                node.setTerminalValue(supplier.get());
            }
            return node.getTerminalValue();
        }
        int slash = filter.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int segLen = endIndex - startIndex;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (segLen == 1 && filter.charAt(startIndex) == '#' && slash < 0) {
            if (node.getHashValue() == null) {
                node.setHashValue(supplier.get());
            }
            return node.getHashValue();
        }
        GenericTopicTrieNode<V> next = (segLen == 1 && filter.charAt(startIndex) == '+')
            ? node.getOrCreateWildcardChild()
            : node.getOrCreateLiteralChild(filter.substring(startIndex, endIndex));
        return computeIfAbsent(next, filter, nextStart, supplier);
    }

    private V get(GenericTopicTrieNode<V> node, String filter, int startIndex) {
        if (node == null) {
            return null;
        }
        int len = filter.length();
        if (startIndex > len) {
            return node.getTerminalValue();
        }
        int slash = filter.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int segLen = endIndex - startIndex;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (segLen == 1 && filter.charAt(startIndex) == '#' && slash < 0) {
            return node.getHashValue();
        }
        GenericTopicTrieNode<V> next = (segLen == 1 && filter.charAt(startIndex) == '+')
            ? node.getWildcardChild()
            : node.getLiteralChild(filter.substring(startIndex, endIndex));
        return get(next, filter, nextStart);
    }

    private boolean remove(GenericTopicTrieNode<V> node, String filter, int startIndex) {
        if (node == null) {
            return false;
        }
        int len = filter.length();
        if (startIndex > len) {
            node.setTerminalValue(null);
            return node.isEmpty();
        }
        int slash = filter.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int segLen = endIndex - startIndex;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (segLen == 1 && filter.charAt(startIndex) == '#' && slash < 0) {
            node.setHashValue(null);
            return node.isEmpty();
        }
        boolean isPlus = segLen == 1 && filter.charAt(startIndex) == '+';
        String level = isPlus ? null : filter.substring(startIndex, endIndex);
        GenericTopicTrieNode<V> next = isPlus ? node.getWildcardChild() : node.getLiteralChild(level);
        if (next == null) {
            return false;
        }
        boolean empty = remove(next, filter, nextStart);
        if (empty) {
            if (isPlus) {
                node.clearWildcardChild(next);
            } else {
                node.removeLiteralChild(level, next);
            }
        }
        return node.isEmpty();
    }

    private void collect(GenericTopicTrieNode<V> node, String topic, int startIndex, Consumer<V> consumer) {
        if (node == null) {
            return;
        }
        // MQTT-4.7.2-1: at the root, '#' and '+' never match a topic level that starts with '$'.
        boolean reservedRootLevel = startIndex == 0 && com.jmqx.common.TopicMatcher.startsWithDollar(topic);
        if (!reservedRootLevel) {
            V hashValue = node.getHashValue();
            if (hashValue != null) {
                consumer.accept(hashValue);
            }
        }
        int len = topic.length();
        if (startIndex > len) {
            V terminalValue = node.getTerminalValue();
            if (terminalValue != null) {
                consumer.accept(terminalValue);
            }
            return;
        }
        int slash = topic.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (node.hasLiteralChildren()) {
            GenericTopicTrieNode<V> literalChild = node.getLiteralChild(topic.substring(startIndex, endIndex));
            if (literalChild != null) {
                collect(literalChild, topic, nextStart, consumer);
            }
        }
        GenericTopicTrieNode<V> wildcardChild = reservedRootLevel ? null : node.getWildcardChild();
        if (wildcardChild != null) {
            collect(wildcardChild, topic, nextStart, consumer);
        }
    }
}
