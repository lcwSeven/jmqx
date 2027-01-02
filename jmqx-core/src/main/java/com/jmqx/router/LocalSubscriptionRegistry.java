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

import com.jmqx.common.SharedSubscription;
import com.jmqx.common.TopicMatcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.StampedLock;

/**
 * Two-tier local subscription registry:
 * <ol>
 *   <li>Tier 1 ({@code exactSubscriptions}): lock-free O(1) lookup for non-wildcard filters.
 *       Single-subscriber topics store a raw {@code String} reference instead of a {@code Set}.</li>
 *   <li>Tier 2 ({@code wildcardTopicTrieNode}): lazy-allocated Topic Trie holding only filters
 *       containing {@code +} or {@code #}, traversed via zero-regex {@code indexOf('/')} scanning.</li>
 * </ol>
 *
 * @author liucaiwen
 * @date 2026/4/11
 */
public class LocalSubscriptionRegistry implements SubscriptionRegistry {
    /**
     * Per-client subscription snapshot: clientId -> (topicFilter -> qos).
     */
    private final ConcurrentMap<String, ClientSubscriptions> subscriptionsByClient = new ConcurrentHashMap<>();
    /**
     * Tier 1: exact topic hash table (normalized real topic -> bucket).
     */
    private final ConcurrentMap<String, ExactTopicBucket> exactSubscriptions = new ConcurrentHashMap<>();
    /**
     * Tier 2: wildcard-only topic Trie protected by StampedLock.
     */
    private final TopicTrieNode wildcardTopicTrieNode = new TopicTrieNode();
    /**
     * Number of active subscription entries currently stored inside {@code wildcardTopicTrieNode}.
     * When zero, Tier 2 traversal is skipped entirely on the publish hot path.
     */
    private final AtomicInteger wildcardSubscriptionCount = new AtomicInteger(0);
    /**
     * Local topic reference counts: topicFilter -> ref count.
     */
    private final ConcurrentMap<String, AtomicInteger> topicRefCount = new ConcurrentHashMap<>();
    /**
     * Guards wildcard Trie mutations and read-traversal consistency.
     */
    private final StampedLock trieLock = new StampedLock();

    @Override
    public boolean subscribeAndCheckFirst(String clientId, String topicFilter, int qos) {
        return subscribeAndCheckFirst(clientId, topicFilter, SubscriptionOptions.qosOnly(qos));
    }

    @Override
    public boolean subscribeAndCheckFirst(String clientId, String topicFilter, SubscriptionOptions options) {
        if (clientId == null || clientId.isBlank() || topicFilter == null || topicFilter.isBlank()) {
            return false;
        }
        boolean added = subscriptionsByClient
            .computeIfAbsent(clientId, ignored -> new ClientSubscriptions())
            .put(topicFilter, options);
        if (!added) {
            return false;
        }
        boolean firstLocal = incrementAndCheckFirst(topicFilter);
        SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
        String realFilter = shared != null ? shared.topicFilter() : topicFilter;
        String group = shared != null ? shared.group() : null;
        boolean isShared = shared != null;

        if (!TopicMatcher.hasWildcard(realFilter)) {
            addExact(realFilter, clientId, group, isShared);
            return firstLocal;
        }

        long stamp = trieLock.writeLock();
        try {
            insertFilter(wildcardTopicTrieNode, realFilter, 0, clientId, group, isShared);
            wildcardSubscriptionCount.incrementAndGet();
        } finally {
            trieLock.unlockWrite(stamp);
        }
        return firstLocal;
    }

    @Override
    public boolean unsubscribeAndCheckLast(String clientId, String topicFilter) {
        if (clientId == null || clientId.isBlank() || topicFilter == null || topicFilter.isBlank()) {
            return false;
        }
        ClientSubscriptions clientSubscriptions = subscriptionsByClient.get(clientId);
        if (clientSubscriptions == null) {
            return false;
        }
        if (!clientSubscriptions.removeIfPresent(topicFilter)) {
            return false;
        }
        boolean lastLocal = decrementAndCheckLast(topicFilter);
        SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
        String realFilter = shared != null ? shared.topicFilter() : topicFilter;
        String group = shared != null ? shared.group() : null;
        boolean isShared = shared != null;

        if (!TopicMatcher.hasWildcard(realFilter)) {
            removeExact(realFilter, clientId, group, isShared);
        } else {
            long stamp = trieLock.writeLock();
            try {
                removeFilter(wildcardTopicTrieNode, realFilter, 0, clientId, group, isShared);
                wildcardSubscriptionCount.decrementAndGet();
            } finally {
                trieLock.unlockWrite(stamp);
            }
        }
        if (clientSubscriptions.isEmpty()) {
            subscriptionsByClient.remove(clientId, clientSubscriptions);
        }
        return lastLocal;
    }

    @Override
    public Set<String> unsubscribeBatchAndCollectLast(String clientId, List<String> topicFilters) {
        if (clientId == null || clientId.isBlank() || topicFilters == null || topicFilters.isEmpty()) {
            return Collections.emptySet();
        }
        ClientSubscriptions clientSubscriptions = subscriptionsByClient.get(clientId);
        if (clientSubscriptions == null) {
            return Collections.emptySet();
        }
        List<ParsedFilter> wildcardRemovals = null;
        Set<String> lastTopics = new LinkedHashSet<>();
        for (String topicFilter : topicFilters) {
            if (topicFilter == null || topicFilter.isBlank()) {
                continue;
            }
            if (!clientSubscriptions.removeIfPresent(topicFilter)) {
                continue;
            }
            if (decrementAndCheckLast(topicFilter)) {
                lastTopics.add(topicFilter);
            }
            ParsedFilter parsed = parseFilter(topicFilter);
            if (!parsed.wildcard()) {
                removeExact(parsed.realFilter(), clientId, parsed.group(), parsed.shared());
            } else {
                if (wildcardRemovals == null) {
                    wildcardRemovals = new ArrayList<>();
                }
                wildcardRemovals.add(parsed);
            }
        }
        if (wildcardRemovals != null && !wildcardRemovals.isEmpty()) {
            long stamp = trieLock.writeLock();
            try {
                for (ParsedFilter parsed : wildcardRemovals) {
                    removeFilter(wildcardTopicTrieNode, parsed.realFilter(), 0, clientId, parsed.group(), parsed.shared());
                    wildcardSubscriptionCount.decrementAndGet();
                }
            } finally {
                trieLock.unlockWrite(stamp);
            }
        }
        if (clientSubscriptions.isEmpty()) {
            subscriptionsByClient.remove(clientId, clientSubscriptions);
        }
        return lastTopics;
    }

    @Override
    public Set<String> removeClientAndCollectLastTopics(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return Collections.emptySet();
        }
        ClientSubscriptions subscriptions = subscriptionsByClient.remove(clientId);
        if (subscriptions == null || subscriptions.isEmpty()) {
            return Collections.emptySet();
        }
        Map<String, Integer> snapshot = subscriptions.snapshot();
        Set<String> lastTopics = new HashSet<>();
        List<ParsedFilter> wildcardRemovals = null;
        for (String topicFilter : snapshot.keySet()) {
            if (topicFilter == null || topicFilter.isBlank()) {
                continue;
            }
            if (decrementAndCheckLast(topicFilter)) {
                lastTopics.add(topicFilter);
            }
            ParsedFilter parsed = parseFilter(topicFilter);
            if (!parsed.wildcard()) {
                removeExact(parsed.realFilter(), clientId, parsed.group(), parsed.shared());
            } else {
                if (wildcardRemovals == null) {
                    wildcardRemovals = new ArrayList<>();
                }
                wildcardRemovals.add(parsed);
            }
        }
        if (wildcardRemovals != null && !wildcardRemovals.isEmpty()) {
            long stamp = trieLock.writeLock();
            try {
                for (ParsedFilter parsed : wildcardRemovals) {
                    removeFilter(wildcardTopicTrieNode, parsed.realFilter(), 0, clientId, parsed.group(), parsed.shared());
                    wildcardSubscriptionCount.decrementAndGet();
                }
            } finally {
                trieLock.unlockWrite(stamp);
            }
        }
        return lastTopics;
    }

    @Override
    public SubscriptionMatchResult findSubscriptionMatch(String topic) {
        if (topic == null || topic.isBlank()) {
            return new SubscriptionMatchResult(Collections.emptySet(), Collections.emptyMap());
        }
        if (wildcardSubscriptionCount.get() == 0) {
            ExactTopicBucket bucket = exactSubscriptions.get(topic);
            if (bucket == null) {
                return new SubscriptionMatchResult(Collections.emptySet(), Collections.emptyMap());
            }
            return bucket.toMatchResult();
        }
        Set<String> directSubscribers = new LinkedHashSet<>();
        Map<String, Set<String>> sharedSubscribersByGroup = new HashMap<>();
        collectSubscriptionMatch(topic, directSubscribers, sharedSubscribersByGroup);
        return new SubscriptionMatchResult(directSubscribers, sharedSubscribersByGroup);
    }

    @Override
    public void collectSubscriptionMatch(
        String topic,
        Set<String> directSubscribersOut,
        Map<String, Set<String>> sharedSubscribersOut
    ) {
        if (topic == null || topic.isBlank()) {
            return;
        }
        ExactTopicBucket bucket = exactSubscriptions.get(topic);
        if (bucket != null) {
            bucket.collectInto(directSubscribersOut, sharedSubscribersOut);
        }
        if (wildcardSubscriptionCount.get() == 0) {
            return;
        }
        long optimistic = trieLock.tryOptimisticRead();
        if (optimistic != 0L) {
            collectWildcardMatches(wildcardTopicTrieNode, topic, 0, directSubscribersOut, sharedSubscribersOut);
            if (trieLock.validate(optimistic)) {
                return;
            }
        }
        directSubscribersOut.clear();
        sharedSubscribersOut.clear();
        ExactTopicBucket freshBucket = exactSubscriptions.get(topic);
        if (freshBucket != null) {
            freshBucket.collectInto(directSubscribersOut, sharedSubscribersOut);
        }
        long stamp = trieLock.readLock();
        try {
            if (wildcardSubscriptionCount.get() > 0) {
                collectWildcardMatches(wildcardTopicTrieNode, topic, 0, directSubscribersOut, sharedSubscribersOut);
            }
        } finally {
            trieLock.unlockRead(stamp);
        }
    }

    @Override
    public boolean hasMatch(String topic) {
        if (topic == null || topic.isBlank()) {
            return false;
        }
        ExactTopicBucket bucket = exactSubscriptions.get(topic);
        if (bucket != null && !bucket.isEmpty()) {
            return true;
        }
        if (wildcardSubscriptionCount.get() == 0) {
            return false;
        }
        long optimistic = trieLock.tryOptimisticRead();
        if (optimistic != 0L) {
            boolean matched = hasWildcardMatch(wildcardTopicTrieNode, topic, 0);
            if (trieLock.validate(optimistic)) {
                return matched;
            }
        }
        long stamp = trieLock.readLock();
        try {
            return wildcardSubscriptionCount.get() > 0 && hasWildcardMatch(wildcardTopicTrieNode, topic, 0);
        } finally {
            trieLock.unlockRead(stamp);
        }
    }

    @Override
    public Map<String, Integer> findSubscriptions(String clientId) {
        ClientSubscriptions subscriptions = subscriptionsByClient.get(clientId);
        if (subscriptions == null) {
            return Collections.emptyMap();
        }
        return subscriptions.snapshot();
    }

    @Override
    public Set<String> topicFilters() {
        // topicRefCount holds exactly the filters with at least one local subscriber; entries are
        // removed as soon as the count drops to zero.
        return Set.copyOf(topicRefCount.keySet());
    }

    @Override
    public SubscriptionOptions findSubscriptionOptions(String clientId, String topicFilter) {
        ClientSubscriptions subscriptions = subscriptionsByClient.get(clientId);
        if (subscriptions == null || topicFilter == null) {
            return null;
        }
        return subscriptions.getOptions(topicFilter);
    }

    @Override
    public SubscriptionOptions findMatchingSubscriptionOptions(String clientId, String topic) {
        ClientSubscriptions subscriptions = subscriptionsByClient.get(clientId);
        if (subscriptions == null || topic == null || topic.isBlank()) {
            return null;
        }
        Map<String, SubscriptionOptions> snapshot = subscriptions.optionsSnapshot();
        if (snapshot.isEmpty()) {
            return null;
        }
        int bestQos = -1;
        boolean noLocal = false;
        boolean retainAsPublished = false;
        int retainHandling = 0;
        int subscriptionId = 0;
        for (Map.Entry<String, SubscriptionOptions> entry : snapshot.entrySet()) {
            SharedSubscription.Parsed shared = SharedSubscription.parse(entry.getKey());
            String realFilter = shared != null ? shared.topicFilter() : entry.getKey();
            if (!TopicMatcher.matches(realFilter, topic)) {
                continue;
            }
            SubscriptionOptions opt = entry.getValue();
            if (opt.qos() > bestQos) {
                bestQos = opt.qos();
                retainHandling = opt.retainHandling();
            }
            if (opt.noLocal()) {
                noLocal = true;
            }
            if (opt.retainAsPublished()) {
                retainAsPublished = true;
            }
            if (subscriptionId == 0 && opt.subscriptionId() > 0) {
                subscriptionId = opt.subscriptionId();
            }
        }
        if (bestQos < 0) {
            return null;
        }
        return new SubscriptionOptions(bestQos, noLocal, retainAsPublished, retainHandling, subscriptionId);
    }

    private void addExact(String realFilter, String clientId, String group, boolean shared) {
        exactSubscriptions.compute(realFilter, (ignored, existing) -> {
            ExactTopicBucket bucket = existing != null ? existing : new ExactTopicBucket();
            bucket.add(clientId, group, shared);
            return bucket;
        });
    }

    private void removeExact(String realFilter, String clientId, String group, boolean shared) {
        exactSubscriptions.computeIfPresent(realFilter, (ignored, bucket) -> {
            bucket.remove(clientId, group, shared);
            return bucket.isEmpty() ? null : bucket;
        });
    }

    private void insertFilter(
        TopicTrieNode node,
        String filter,
        int startIndex,
        String clientId,
        String sharedGroup,
        boolean shared
    ) {
        int len = filter.length();
        if (startIndex > len) {
            node.addTerminal(clientId, sharedGroup, shared);
            return;
        }
        int slash = filter.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int segLen = endIndex - startIndex;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (segLen == 1 && filter.charAt(startIndex) == '#' && slash < 0) {
            node.addHash(clientId, sharedGroup, shared);
            return;
        }
        TopicTrieNode nextNode = (segLen == 1 && filter.charAt(startIndex) == '+')
            ? node.getOrCreateWildcardChild()
            : node.getOrCreateLiteralChild(filter.substring(startIndex, endIndex));
        insertFilter(nextNode, filter, nextStart, clientId, sharedGroup, shared);
    }

    private boolean removeFilter(
        TopicTrieNode node,
        String filter,
        int startIndex,
        String clientId,
        String sharedGroup,
        boolean shared
    ) {
        int len = filter.length();
        if (startIndex > len) {
            node.removeTerminal(clientId, sharedGroup, shared);
            return node.isEmpty();
        }
        int slash = filter.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int segLen = endIndex - startIndex;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (segLen == 1 && filter.charAt(startIndex) == '#' && slash < 0) {
            node.removeHash(clientId, sharedGroup, shared);
            return node.isEmpty();
        }
        boolean isSingleWildcard = segLen == 1 && filter.charAt(startIndex) == '+';
        String level = isSingleWildcard ? null : filter.substring(startIndex, endIndex);
        TopicTrieNode nextNode = isSingleWildcard ? node.getWildcardChild() : node.getLiteralChild(level);
        if (nextNode == null) {
            return false;
        }
        boolean childEmpty = removeFilter(nextNode, filter, nextStart, clientId, sharedGroup, shared);
        if (childEmpty) {
            if (isSingleWildcard) {
                node.clearWildcardChild(nextNode);
            } else {
                node.removeLiteralChild(level, nextNode);
            }
        }
        return node.isEmpty();
    }

    private void collectWildcardMatches(
        TopicTrieNode node,
        String topic,
        int startIndex,
        Set<String> directSubscribers,
        Map<String, Set<String>> sharedSubscribersByGroup
    ) {
        if (node == null) {
            return;
        }
        // MQTT-4.7.2-1: at the root, '#' and '+' never match a topic level that starts with '$'.
        boolean reservedRootLevel = startIndex == 0 && TopicMatcher.startsWithDollar(topic);
        if (!reservedRootLevel) {
            node.collectHash(directSubscribers, sharedSubscribersByGroup);
        }
        int len = topic.length();
        if (startIndex > len) {
            node.collectTerminal(directSubscribers, sharedSubscribersByGroup);
            return;
        }
        int slash = topic.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (node.hasLiteralChildren()) {
            TopicTrieNode literalChild = node.getLiteralChild(topic.substring(startIndex, endIndex));
            if (literalChild != null) {
                collectWildcardMatches(literalChild, topic, nextStart, directSubscribers, sharedSubscribersByGroup);
            }
        }
        TopicTrieNode wildcardChild = reservedRootLevel ? null : node.getWildcardChild();
        if (wildcardChild != null) {
            collectWildcardMatches(wildcardChild, topic, nextStart, directSubscribers, sharedSubscribersByGroup);
        }
    }

    private boolean hasWildcardMatch(TopicTrieNode node, String topic, int startIndex) {
        if (node == null) {
            return false;
        }
        boolean reservedRootLevel = startIndex == 0 && TopicMatcher.startsWithDollar(topic);
        if (!reservedRootLevel && node.hasHashMatch()) {
            return true;
        }
        int len = topic.length();
        if (startIndex > len) {
            return node.hasTerminalMatch();
        }
        int slash = topic.indexOf('/', startIndex);
        int endIndex = slash < 0 ? len : slash;
        int nextStart = slash < 0 ? len + 1 : slash + 1;

        if (node.hasLiteralChildren()) {
            TopicTrieNode literalChild = node.getLiteralChild(topic.substring(startIndex, endIndex));
            if (literalChild != null && hasWildcardMatch(literalChild, topic, nextStart)) {
                return true;
            }
        }
        TopicTrieNode wildcardChild = reservedRootLevel ? null : node.getWildcardChild();
        return wildcardChild != null && hasWildcardMatch(wildcardChild, topic, nextStart);
    }

    private static ParsedFilter parseFilter(String topicFilter) {
        SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
        String realFilter = shared != null ? shared.topicFilter() : topicFilter;
        return new ParsedFilter(
            realFilter,
            shared != null ? shared.group() : null,
            shared != null,
            TopicMatcher.hasWildcard(realFilter)
        );
    }

    /**
     * Increments ref count and returns whether this is the first local subscription to the topic.
     */
    private boolean incrementAndCheckFirst(String topicFilter) {
        AtomicInteger ref = topicRefCount.computeIfAbsent(topicFilter, ignored -> new AtomicInteger(0));
        return ref.incrementAndGet() == 1;
    }

    /**
     * Decrements ref count and returns whether it reached 0 (last local subscription removed).
     */
    private boolean decrementAndCheckLast(String topicFilter) {
        final boolean[] last = {false};
        topicRefCount.computeIfPresent(topicFilter, (ignored, ref) -> {
            int current = ref.decrementAndGet();
            if (current <= 0) {
                last[0] = true;
                return null;
            }
            return ref;
        });
        return last[0];
    }

    private record ParsedFilter(String realFilter, String group, boolean shared, boolean wildcard) {
    }

    /**
     * Compact exact-topic bucket.
     *
     * <p>Single direct subscriber is stored directly as a {@code String} without allocating a {@code Set}.</p>
     */
    private static final class ExactTopicBucket {
        private volatile Object direct;
        private volatile ConcurrentMap<String, Set<String>> shared;

        @SuppressWarnings("unchecked")
        void add(String clientId, String group, boolean isShared) {
            if (!isShared) {
                Object current = direct;
                if (current == null) {
                    direct = clientId;
                    return;
                }
                if (current instanceof String existing) {
                    if (existing.equals(clientId)) {
                        return;
                    }
                    Set<String> set = ConcurrentHashMap.newKeySet(4);
                    set.add(existing);
                    set.add(clientId);
                    direct = set;
                    return;
                }
                ((Set<String>) current).add(clientId);
                return;
            }
            ConcurrentMap<String, Set<String>> sharedMap = shared;
            if (sharedMap == null) {
                sharedMap = new ConcurrentHashMap<>(4);
                shared = sharedMap;
            }
            sharedMap.computeIfAbsent(group, ignored -> ConcurrentHashMap.newKeySet(4)).add(clientId);
        }

        @SuppressWarnings("unchecked")
        void remove(String clientId, String group, boolean isShared) {
            if (!isShared) {
                Object current = direct;
                if (current == null) {
                    return;
                }
                if (current instanceof String existing) {
                    if (existing.equals(clientId)) {
                        direct = null;
                    }
                    return;
                }
                Set<String> set = (Set<String>) current;
                set.remove(clientId);
                if (set.size() == 1) {
                    direct = set.iterator().next();
                } else if (set.isEmpty()) {
                    direct = null;
                }
                return;
            }
            ConcurrentMap<String, Set<String>> sharedMap = shared;
            if (sharedMap == null || group == null) {
                return;
            }
            Set<String> clients = sharedMap.get(group);
            if (clients != null) {
                clients.remove(clientId);
                if (clients.isEmpty()) {
                    sharedMap.remove(group, clients);
                }
            }
            if (sharedMap.isEmpty()) {
                shared = null;
            }
        }

        boolean isEmpty() {
            Object d = direct;
            ConcurrentMap<String, Set<String>> s = shared;
            return d == null && (s == null || s.isEmpty());
        }

        @SuppressWarnings("unchecked")
        void collectInto(Set<String> directOut, Map<String, Set<String>> sharedOut) {
            Object current = direct;
            if (current instanceof String single) {
                directOut.add(single);
            } else if (current instanceof Set<?> set && !set.isEmpty()) {
                directOut.addAll((Set<String>) set);
            }
            ConcurrentMap<String, Set<String>> sharedMap = shared;
            if (sharedMap != null && !sharedMap.isEmpty()) {
                sharedMap.forEach((group, clients) -> {
                    if (clients != null && !clients.isEmpty()) {
                        sharedOut.computeIfAbsent(group, ignored -> new HashSet<>()).addAll(clients);
                    }
                });
            }
        }

        @SuppressWarnings("unchecked")
        SubscriptionMatchResult toMatchResult() {
            Object current = direct;
            ConcurrentMap<String, Set<String>> sharedMap = shared;
            if ((sharedMap == null || sharedMap.isEmpty()) && current instanceof String single) {
                return new SubscriptionMatchResult(Collections.singleton(single), Collections.emptyMap());
            }
            Set<String> directOut = current == null ? Collections.emptySet() : new LinkedHashSet<>();
            Map<String, Set<String>> sharedOut = (sharedMap == null || sharedMap.isEmpty())
                ? Collections.emptyMap()
                : new HashMap<>(sharedMap.size());
            if (current instanceof String single) {
                directOut.add(single);
            } else if (current instanceof Set<?> set && !set.isEmpty()) {
                directOut.addAll((Set<String>) set);
            }
            if (sharedMap != null && !sharedMap.isEmpty()) {
                sharedMap.forEach((group, clients) -> {
                    if (clients != null && !clients.isEmpty()) {
                        sharedOut.put(group, new HashSet<>(clients));
                    }
                });
            }
            return new SubscriptionMatchResult(directOut, sharedOut);
        }
    }
}
