package com.jmqx.router;

/**
 * MQTT 5.0 subscription options (compatible with MQTT 3.1.1).
 *
 * @param qos               maximum QoS (0/1/2)
 * @param noLocal           whether to suppress loopback delivery of messages published by this client (MQTT 5.0)
 * @param retainAsPublished whether to preserve the original retain flag when forwarding (MQTT 5.0)
 * @param retainHandling    retained message handling on subscribe: 0=always send, 1=send only for new subscriptions, 2=do not send
 * @param subscriptionId    MQTT 5.0 Subscription Identifier (0 if unset)
 */
public record SubscriptionOptions(
        int qos,
        boolean noLocal,
        boolean retainAsPublished,
        int retainHandling,
        int subscriptionId
) {
    public SubscriptionOptions {
        qos = Math.max(0, Math.min(2, qos));
        retainHandling = Math.max(0, Math.min(2, retainHandling));
        subscriptionId = Math.max(0, subscriptionId);
    }

    public static SubscriptionOptions qosOnly(int qos) {
        return new SubscriptionOptions(qos, false, false, 0, 0);
    }
}
