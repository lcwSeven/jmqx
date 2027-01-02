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

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Lazy-allocated Trie node that stores direct and shared subscribers for terminal and hash matches.
 *
 * <p>All internal maps/sets are initialized on first write and nulled out when emptied so
 * sparse wildcard trees keep minimal heap footprint. ConcurrentHashMap-backed structures
 * remain safe under {@code StampedLock.tryOptimisticRead()}.</p>
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public class TopicTrieNode {
    private static final int INITIAL_CAPACITY = 4;

    private volatile ConcurrentMap<String, TopicTrieNode> children;
    private volatile TopicTrieNode wildcardChild;
    private volatile Set<String> terminalSubscribers;
    private volatile Set<String> hashSubscribers;
    private volatile ConcurrentMap<String, Set<String>> terminalSharedSubscribers;
    private volatile ConcurrentMap<String, Set<String>> hashSharedSubscribers;

    public TopicTrieNode getOrCreateWildcardChild() {
        TopicTrieNode current = wildcardChild;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (wildcardChild == null) {
                wildcardChild = new TopicTrieNode();
            }
            return wildcardChild;
        }
    }

    public TopicTrieNode getOrCreateLiteralChild(String level) {
        ConcurrentMap<String, TopicTrieNode> map = children;
        if (map == null) {
            map = new ConcurrentHashMap<>(INITIAL_CAPACITY);
            children = map;
        }
        return map.computeIfAbsent(level, ignored -> new TopicTrieNode());
    }

    public TopicTrieNode getLiteralChild(String level) {
        ConcurrentMap<String, TopicTrieNode> map = children;
        return map == null ? null : map.get(level);
    }

    public boolean hasLiteralChildren() {
        ConcurrentMap<String, TopicTrieNode> map = children;
        return map != null && !map.isEmpty();
    }

    public void removeLiteralChild(String level, TopicTrieNode expected) {
        ConcurrentMap<String, TopicTrieNode> map = children;
        if (map == null) {
            return;
        }
        map.remove(level, expected);
        if (map.isEmpty()) {
            children = null;
        }
    }

    public TopicTrieNode getWildcardChild() {
        return wildcardChild;
    }

    public void clearWildcardChild(TopicTrieNode expected) {
        if (wildcardChild == expected) {
            wildcardChild = null;
        }
    }

    public void addTerminal(String clientId, String group, boolean shared) {
        if (!shared) {
            Set<String> set = terminalSubscribers;
            if (set == null) {
                set = ConcurrentHashMap.newKeySet(INITIAL_CAPACITY);
                terminalSubscribers = set;
            }
            set.add(clientId);
            return;
        }
        ConcurrentMap<String, Set<String>> map = terminalSharedSubscribers;
        if (map == null) {
            map = new ConcurrentHashMap<>(INITIAL_CAPACITY);
            terminalSharedSubscribers = map;
        }
        map.computeIfAbsent(group, ignored -> ConcurrentHashMap.newKeySet(INITIAL_CAPACITY)).add(clientId);
    }

    public void removeTerminal(String clientId, String group, boolean shared) {
        if (!shared) {
            Set<String> set = terminalSubscribers;
            if (set != null) {
                set.remove(clientId);
                if (set.isEmpty()) {
                    terminalSubscribers = null;
                }
            }
            return;
        }
        ConcurrentMap<String, Set<String>> map = terminalSharedSubscribers;
        if (map != null && removeSharedClient(map, group, clientId)) {
            terminalSharedSubscribers = null;
        }
    }

    public void addHash(String clientId, String group, boolean shared) {
        if (!shared) {
            Set<String> set = hashSubscribers;
            if (set == null) {
                set = ConcurrentHashMap.newKeySet(INITIAL_CAPACITY);
                hashSubscribers = set;
            }
            set.add(clientId);
            return;
        }
        ConcurrentMap<String, Set<String>> map = hashSharedSubscribers;
        if (map == null) {
            map = new ConcurrentHashMap<>(INITIAL_CAPACITY);
            hashSharedSubscribers = map;
        }
        map.computeIfAbsent(group, ignored -> ConcurrentHashMap.newKeySet(INITIAL_CAPACITY)).add(clientId);
    }

    public void removeHash(String clientId, String group, boolean shared) {
        if (!shared) {
            Set<String> set = hashSubscribers;
            if (set != null) {
                set.remove(clientId);
                if (set.isEmpty()) {
                    hashSubscribers = null;
                }
            }
            return;
        }
        ConcurrentMap<String, Set<String>> map = hashSharedSubscribers;
        if (map != null && removeSharedClient(map, group, clientId)) {
            hashSharedSubscribers = null;
        }
    }

    public void collectTerminal(Set<String> directSubscribers, Map<String, Set<String>> sharedSubscribersByGroup) {
        Set<String> direct = terminalSubscribers;
        if (direct != null && !direct.isEmpty()) {
            directSubscribers.addAll(direct);
        }
        ConcurrentMap<String, Set<String>> shared = terminalSharedSubscribers;
        if (shared != null && !shared.isEmpty()) {
            collectShared(shared, sharedSubscribersByGroup);
        }
    }

    public void collectHash(Set<String> directSubscribers, Map<String, Set<String>> sharedSubscribersByGroup) {
        Set<String> direct = hashSubscribers;
        if (direct != null && !direct.isEmpty()) {
            directSubscribers.addAll(direct);
        }
        ConcurrentMap<String, Set<String>> shared = hashSharedSubscribers;
        if (shared != null && !shared.isEmpty()) {
            collectShared(shared, sharedSubscribersByGroup);
        }
    }

    public boolean hasTerminalMatch() {
        Set<String> direct = terminalSubscribers;
        if (direct != null && !direct.isEmpty()) {
            return true;
        }
        ConcurrentMap<String, Set<String>> shared = terminalSharedSubscribers;
        return shared != null && !shared.isEmpty();
    }

    public boolean hasHashMatch() {
        Set<String> direct = hashSubscribers;
        if (direct != null && !direct.isEmpty()) {
            return true;
        }
        ConcurrentMap<String, Set<String>> shared = hashSharedSubscribers;
        return shared != null && !shared.isEmpty();
    }

    public boolean isEmpty() {
        ConcurrentMap<String, TopicTrieNode> c = children;
        Set<String> t = terminalSubscribers;
        Set<String> h = hashSubscribers;
        ConcurrentMap<String, Set<String>> ts = terminalSharedSubscribers;
        ConcurrentMap<String, Set<String>> hs = hashSharedSubscribers;
        return (c == null || c.isEmpty())
            && wildcardChild == null
            && (t == null || t.isEmpty())
            && (h == null || h.isEmpty())
            && (ts == null || ts.isEmpty())
            && (hs == null || hs.isEmpty());
    }

    private static void collectShared(Map<String, Set<String>> source, Map<String, Set<String>> target) {
        source.forEach((group, subscribers) -> {
            if (subscribers != null && !subscribers.isEmpty()) {
                target.computeIfAbsent(group, ignored -> new HashSet<>()).addAll(subscribers);
            }
        });
    }

    private static boolean removeSharedClient(
        ConcurrentMap<String, Set<String>> sharedSubscribers,
        String group,
        String clientId
    ) {
        if (group == null) {
            return sharedSubscribers.isEmpty();
        }
        Set<String> clients = sharedSubscribers.get(group);
        if (clients != null) {
            clients.remove(clientId);
            if (clients.isEmpty()) {
                sharedSubscribers.remove(group, clients);
            }
        }
        return sharedSubscribers.isEmpty();
    }
}
