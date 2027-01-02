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

package com.jmqx.session;

import io.netty.handler.codec.mqtt.MqttProperties;

/**
 * Pending message in the offline queue or Receive Maximum backpressure queue.
 */
public record QueuedPublish(
        String topic,
        byte[] payload,
        int qos,
        boolean retain,
        long expireAtMs,
        MqttProperties properties,
        int subscriptionId,
        long storageSeq
) {
    public QueuedPublish(String topic, byte[] payload, int qos, boolean retain, long expireAtMs, MqttProperties properties) {
        this(topic, payload, qos, retain, expireAtMs, properties, 0, 0L);
    }

    public QueuedPublish(String topic, byte[] payload, int qos, boolean retain, long expireAtMs, MqttProperties properties, int subscriptionId) {
        this(topic, payload, qos, retain, expireAtMs, properties, subscriptionId, 0L);
    }

    public QueuedPublish withStorageSeq(long seq) {
        return new QueuedPublish(topic, payload, qos, retain, expireAtMs, properties, subscriptionId, seq);
    }

    public boolean isExpired(long nowMs) {
        return expireAtMs > 0L && nowMs >= expireAtMs;
    }
}
