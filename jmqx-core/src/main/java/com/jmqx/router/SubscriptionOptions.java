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
