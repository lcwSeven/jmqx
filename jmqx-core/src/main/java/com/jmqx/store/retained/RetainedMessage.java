package com.jmqx.store.retained;

/**
 * Retained message entity.
 *
 * @param topic      message topic
 * @param payload    message payload
 * @param qos        QoS level
 * @param retain     retain flag
 * @param expireAtMs expiration timestamp in milliseconds (0 means never expires)
 * @author liucaiwen
 * @date 2026/4/2
 */
public record RetainedMessage(String topic,
                              byte[] payload,
                              int qos,
                              boolean retain,
                              long expireAtMs) {
    public RetainedMessage(String topic, byte[] payload, int qos, boolean retain) {
        this(topic, payload, qos, retain, 0L);
    }

    public boolean isExpired(long nowMs) {
        return expireAtMs > 0L && nowMs >= expireAtMs;
    }
}
