package com.jmqx.router;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Per-client subscription snapshot container.
 * Maintains a concurrent topicFilter -> SubscriptionOptions map while staying compatible with the legacy QoS view.
 *
 * @author liucaiwen
 * @date 2026/4/11
 */
public class ClientSubscriptions {
    /**
     * Subscriptions for this client, mapping topicFilter to SubscriptionOptions.
     */
    private final ConcurrentMap<String, SubscriptionOptions> subscriptions = new ConcurrentHashMap<>();

    /**
     * Adds or updates a subscription (legacy API).
     *
     * @return true if added, false if an existing subscription was updated
     */
    public boolean put(String topicFilter, int qos) {
        return put(topicFilter, SubscriptionOptions.qosOnly(qos));
    }

    /**
     * Adds or updates a subscription with MQTT 5.0 options.
     *
     * @return true if added, false if an existing subscription was updated
     */
    public boolean put(String topicFilter, SubscriptionOptions options) {
        SubscriptionOptions effective = options == null ? SubscriptionOptions.qosOnly(0) : options;
        SubscriptionOptions previous = subscriptions.put(topicFilter, effective);
        return previous == null;
    }

    /**
     * Returns the subscription options for the given topicFilter.
     */
    public SubscriptionOptions getOptions(String topicFilter) {
        return subscriptions.get(topicFilter);
    }

    /**
     * Removes a subscription.
     */
    public boolean removeIfPresent(String topicFilter) {
        return subscriptions.remove(topicFilter) != null;
    }

    /**
     * Returns whether this client has no subscriptions.
     */
    public boolean isEmpty() {
        return subscriptions.isEmpty();
    }

    /**
     * Returns an immutable snapshot of subscriptions (topicFilter -> qos).
     */
    public Map<String, Integer> snapshot() {
        if (subscriptions.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Integer> copy = new HashMap<>(subscriptions.size());
        subscriptions.forEach((topicFilter, options) -> copy.put(topicFilter, options.qos()));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Returns an immutable snapshot of subscription options (topicFilter -> SubscriptionOptions).
     */
    public Map<String, SubscriptionOptions> optionsSnapshot() {
        if (subscriptions.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new HashMap<>(subscriptions));
    }
}
