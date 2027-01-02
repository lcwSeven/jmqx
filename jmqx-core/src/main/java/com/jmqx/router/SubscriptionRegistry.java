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

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author liucaiwen
 * @date 2026/4/2
 */
public interface SubscriptionRegistry {
    /**
     * Subscribe and return whether this topicFilter becomes the first local subscription.
     */
    boolean subscribeAndCheckFirst(String clientId, String topicFilter, int qos);

    /**
     * Subscribe with full MQTT 5.0 options and return whether this topicFilter becomes the first local subscription.
     */
    default boolean subscribeAndCheckFirst(String clientId, String topicFilter, SubscriptionOptions options) {
        return subscribeAndCheckFirst(clientId, topicFilter, options == null ? 0 : options.qos());
    }

    /**
     * Unsubscribe and return whether this topicFilter is removed from local node completely.
     */
    boolean unsubscribeAndCheckLast(String clientId, String topicFilter);

    /**
     * Every topic filter that currently has at least one local subscriber, in the form the clients
     * subscribed with (shared subscriptions keep their {@code $share/...} prefix).
     */
    default Set<String> topicFilters() {
        return Collections.emptySet();
    }

    /**
     * Unsubscribes in batch and returns the topicFilters whose local ref count dropped to 0.
     * Default implementation delegates one by one; subclasses may override for single-lock batching.
     */
    default Set<String> unsubscribeBatchAndCollectLast(String clientId, List<String> topicFilters) {
        if (topicFilters == null || topicFilters.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> lastTopics = new LinkedHashSet<>();
        for (String topicFilter : topicFilters) {
            if (unsubscribeAndCheckLast(clientId, topicFilter)) {
                lastTopics.add(topicFilter);
            }
        }
        return lastTopics;
    }

    /**
     * Remove client and collect topicFilters that become zero-ref on this node.
     */
    Set<String> removeClientAndCollectLastTopics(String clientId);

    SubscriptionMatchResult findSubscriptionMatch(String topic);

    /**
     * Collects matching direct and shared subscribers into caller-provided reusable buffers.
     */
    default void collectSubscriptionMatch(
        String topic,
        Set<String> directSubscribersOut,
        Map<String, Set<String>> sharedSubscribersOut
    ) {
        SubscriptionMatchResult result = findSubscriptionMatch(topic);
        if (result == null) {
            return;
        }
        directSubscribersOut.addAll(result.getDirectSubscribers());
        result.getSharedSubscribersByGroup().forEach((group, members) ->
            sharedSubscribersOut.computeIfAbsent(group, ignored -> new LinkedHashSet<>()).addAll(members)
        );
    }

    /**
     * Fast existence check used to skip building/routing internal events when nobody subscribes.
     */
    default boolean hasMatch(String topic) {
        SubscriptionMatchResult result = findSubscriptionMatch(topic);
        if (result == null) {
            return false;
        }
        return !result.getDirectSubscribers().isEmpty() || !result.getSharedSubscribersByGroup().isEmpty();
    }

    Map<String, Integer> findSubscriptions(String clientId);

    default SubscriptionOptions findSubscriptionOptions(String clientId, String topicFilter) {
        Map<String, Integer> subs = findSubscriptions(clientId);
        Integer qos = subs.get(topicFilter);
        return qos == null ? null : SubscriptionOptions.qosOnly(qos);
    }

    default SubscriptionOptions findMatchingSubscriptionOptions(String clientId, String topic) {
        Map<String, Integer> subs = findSubscriptions(clientId);
        if (subs.isEmpty()) {
            return null;
        }
        int bestQos = -1;
        for (Map.Entry<String, Integer> entry : subs.entrySet()) {
            String filter = entry.getKey();
            String realFilter = com.jmqx.common.SharedSubscription.normalizeTopicFilter(filter);
            if (com.jmqx.common.TopicMatcher.matches(realFilter, topic)) {
                bestQos = Math.max(bestQos, entry.getValue());
            }
        }
        return bestQos < 0 ? null : SubscriptionOptions.qosOnly(bestQos);
    }
}
