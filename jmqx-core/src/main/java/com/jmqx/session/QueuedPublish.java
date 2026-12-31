package com.jmqx.session;

import io.netty.handler.codec.mqtt.MqttProperties;

/**
 * 离线队列 / Receive Maximum 背压队列中的待投递消息。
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
