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

import com.jmqx.common.TopicMatcher;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.StampedLock;

/**
 * Two-tier, single-pass global subscription registry.
 * <ol>
 *   <li>Tier 1 ({@code exactSubscriptions}): O(1) lookup for non-wildcard filters storing both
 *       normal nodes and shared group nodes in one compact {@link GlobalTopicBucket}.</li>
 *   <li>Tier 2 ({@code wildcardSubscriptions}): single zero-regex Trie storing both normal and
 *       shared group nodes together, eliminating the legacy O(G) loop over all shared groups.</li>
 * </ol>
 */
public class DefaultGlobalSubscriptionRegistry implements GlobalSubscriptionRegistry {
    private static final String NORMAL_PREFIX = "n|";
    private static final String SHARED_PREFIX = "s|";
    private static final GlobalSubscriptionMatch EMPTY_MATCH =
        new GlobalSubscriptionMatch(Collections.emptySet(), Collections.emptyMap());

    private final ConcurrentMap<String, GlobalTopicBucket> exactSubscriptions = new ConcurrentHashMap<>();
    private final TopicTrie<GlobalTopicBucket> wildcardSubscriptions = new TopicTrie<>();
    private final AtomicInteger wildcardCount = new AtomicInteger(0);
    private final ConcurrentMap<String, Set<String>> nodeToTopicKeys = new ConcurrentHashMap<>();
    private final AtomicLong appliedLogIndex = new AtomicLong(0);
    private final StampedLock lock = new StampedLock();

    @Override
    public void apply(GlobalSubscriptionEvent event) {
        if (event == null) {
            return;
        }
        long stamp = lock.writeLock();
        try {
            if (event.getLogIndex() <= appliedLogIndex.get()) {
                return;
            }
            applyEventInternal(event);
            appliedLogIndex.set(event.getLogIndex());
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public void clear() {
        long stamp = lock.writeLock();
        try {
            exactSubscriptions.clear();
            wildcardSubscriptions.clear();
            wildcardCount.set(0);
            nodeToTopicKeys.clear();
            appliedLogIndex.set(0L);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public GlobalSubscriptionMatch match(String topic) {
        if (topic == null || topic.isBlank()) {
            return EMPTY_MATCH;
        }
        if (wildcardCount.get() == 0) {
            GlobalTopicBucket exact = exactSubscriptions.get(topic);
            if (exact == null || exact.isEmpty()) {
                return EMPTY_MATCH;
            }
            Set<String> normalNodes = new LinkedHashSet<>();
            Map<String, Set<String>> shared = new HashMap<>();
            exact.collectInto(normalNodes, shared);
            return new GlobalSubscriptionMatch(normalNodes, shared);
        }

        long optimistic = lock.tryOptimisticRead();
        if (optimistic != 0L) {
            GlobalSubscriptionMatch candidate = collectMatch(topic);
            if (lock.validate(optimistic)) {
                return candidate;
            }
        }
        long stamp = lock.readLock();
        try {
            return collectMatch(topic);
        } finally {
            lock.unlockRead(stamp);
        }
    }

    private GlobalSubscriptionMatch collectMatch(String topic) {
        Set<String> normalNodes = new LinkedHashSet<>();
        Map<String, Set<String>> shared = new HashMap<>();
        GlobalTopicBucket exact = exactSubscriptions.get(topic);
        if (exact != null) {
            exact.collectInto(normalNodes, shared);
        }
        if (wildcardCount.get() > 0) {
            wildcardSubscriptions.forEachMatch(topic, bucket -> bucket.collectInto(normalNodes, shared));
        }
        if (normalNodes.isEmpty() && shared.isEmpty()) {
            return EMPTY_MATCH;
        }
        return new GlobalSubscriptionMatch(normalNodes, shared);
    }

    @Override
    public Map<String, Set<String>> snapshotNodeToTopicKeys() {
        long stamp = lock.readLock();
        try {
            Map<String, Set<String>> snapshot = new HashMap<>(nodeToTopicKeys.size());
            nodeToTopicKeys.forEach((node, keys) -> snapshot.put(node, Set.copyOf(keys)));
            return snapshot;
        } finally {
            lock.unlockRead(stamp);
        }
    }

    @Override
    public long appliedLogIndex() {
        return appliedLogIndex.get();
    }

    private void applyEventInternal(GlobalSubscriptionEvent event) {
        if (event.getType() == GlobalSubscriptionEventType.REGISTER) {
            applyRegister(event.getNodeId(), event.getTopicFilter(), event.getSharedGroup());
        } else {
            applyUnregister(event.getNodeId(), event.getTopicFilter(), event.getSharedGroup());
        }
    }

    private void applyRegister(String nodeId, String topicFilter, String sharedGroup) {
        if (nodeId == null || nodeId.isBlank() || topicFilter == null || topicFilter.isBlank()) {
            return;
        }
        TopicKey topicKey = TopicKey.of(topicFilter, sharedGroup);
        Set<String> topicKeys = nodeToTopicKeys.computeIfAbsent(nodeId, ignored -> ConcurrentHashMap.newKeySet());
        if (!topicKeys.add(topicKey.raw)) {
            return;
        }
        if (!TopicMatcher.hasWildcard(topicKey.topicFilter)) {
            GlobalTopicBucket bucket = exactSubscriptions.computeIfAbsent(topicKey.topicFilter, ignored -> new GlobalTopicBucket());
            bucket.add(nodeId, topicKey.sharedGroup);
            return;
        }
        GlobalTopicBucket bucket = wildcardSubscriptions.computeIfAbsent(topicKey.topicFilter, GlobalTopicBucket::new);
        bucket.add(nodeId, topicKey.sharedGroup);
        wildcardCount.incrementAndGet();
    }

    private void applyUnregister(String nodeId, String topicFilter, String sharedGroup) {
        if (nodeId == null || nodeId.isBlank() || topicFilter == null || topicFilter.isBlank()) {
            return;
        }
        TopicKey topicKey = TopicKey.of(topicFilter, sharedGroup);
        Set<String> topicKeys = nodeToTopicKeys.get(nodeId);
        if (topicKeys == null || !topicKeys.remove(topicKey.raw)) {
            return;
        }
        if (topicKeys.isEmpty()) {
            nodeToTopicKeys.remove(nodeId, topicKeys);
        }
        if (!TopicMatcher.hasWildcard(topicKey.topicFilter)) {
            GlobalTopicBucket bucket = exactSubscriptions.get(topicKey.topicFilter);
            if (bucket != null) {
                bucket.remove(nodeId, topicKey.sharedGroup);
                if (bucket.isEmpty()) {
                    exactSubscriptions.remove(topicKey.topicFilter, bucket);
                }
            }
            return;
        }
        GlobalTopicBucket bucket = wildcardSubscriptions.get(topicKey.topicFilter);
        if (bucket != null) {
            boolean removed = bucket.remove(nodeId, topicKey.sharedGroup);
            if (removed) {
                wildcardCount.decrementAndGet();
            }
            if (bucket.isEmpty()) {
                wildcardSubscriptions.remove(topicKey.topicFilter);
            }
        }
    }

    private static final class GlobalTopicBucket {
        // Volatile references to concurrent collections: match() reads them on the optimistic path,
        // without the lock, while apply() may be mutating them.
        private volatile Set<String> normalNodes;
        private volatile Map<String, Set<String>> sharedGroupToNodes;

        void add(String nodeId, String sharedGroup) {
            if (sharedGroup == null || sharedGroup.isBlank()) {
                if (normalNodes == null) {
                    normalNodes = ConcurrentHashMap.newKeySet(4);
                }
                normalNodes.add(nodeId);
                return;
            }
            // Concurrent map: the match() fast path iterates this without holding the write lock.
            if (sharedGroupToNodes == null) {
                sharedGroupToNodes = new ConcurrentHashMap<>(4);
            }
            sharedGroupToNodes.computeIfAbsent(sharedGroup, ignored -> ConcurrentHashMap.newKeySet(4)).add(nodeId);
        }

        boolean remove(String nodeId, String sharedGroup) {
            if (sharedGroup == null || sharedGroup.isBlank()) {
                if (normalNodes == null) {
                    return false;
                }
                boolean removed = normalNodes.remove(nodeId);
                if (normalNodes.isEmpty()) {
                    normalNodes = null;
                }
                return removed;
            }
            if (sharedGroupToNodes == null) {
                return false;
            }
            Set<String> nodes = sharedGroupToNodes.get(sharedGroup);
            if (nodes == null) {
                return false;
            }
            boolean removed = nodes.remove(nodeId);
            if (nodes.isEmpty()) {
                sharedGroupToNodes.remove(sharedGroup);
            }
            if (sharedGroupToNodes.isEmpty()) {
                sharedGroupToNodes = null;
            }
            return removed;
        }

        boolean isEmpty() {
            return (normalNodes == null || normalNodes.isEmpty())
                && (sharedGroupToNodes == null || sharedGroupToNodes.isEmpty());
        }

        void collectInto(Set<String> normalOut, Map<String, Set<String>> sharedOut) {
            Set<String> normals = this.normalNodes;
            if (normals != null && !normals.isEmpty()) {
                normalOut.addAll(normals);
            }
            Map<String, Set<String>> shared = this.sharedGroupToNodes;
            if (shared != null && !shared.isEmpty()) {
                shared.forEach((group, nodes) -> {
                    if (nodes != null && !nodes.isEmpty()) {
                        sharedOut.computeIfAbsent(group, ignored -> new LinkedHashSet<>()).addAll(nodes);
                    }
                });
            }
        }
    }

    private static final class TopicKey {
        private final String raw;
        private final String topicFilter;
        private final String sharedGroup;

        private TopicKey(String raw, String topicFilter, String sharedGroup) {
            this.raw = raw;
            this.topicFilter = topicFilter;
            this.sharedGroup = sharedGroup;
        }

        private static TopicKey of(String topicFilter, String sharedGroup) {
            if (sharedGroup == null || sharedGroup.isBlank()) {
                return new TopicKey(NORMAL_PREFIX + topicFilter, topicFilter, null);
            }
            // Length-prefixed group: '|' is legal inside a share name, so "a|b" + "c" must not collide
            // with "a" + "b|c".
            return new TopicKey(SHARED_PREFIX + sharedGroup.length() + ":" + sharedGroup + topicFilter, topicFilter, sharedGroup);
        }
    }
}
