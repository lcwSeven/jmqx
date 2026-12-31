package com.jmqx.broker.core;

/**
 * Cached Will message registered at connect time (supports MQTT 5.0 delay interval and message expiry).
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record WillMessage(
        String topic,
        byte[] payload,
        int qos,
        boolean retain,
        long willDelayIntervalSeconds,
        long messageExpiryIntervalSeconds
) {
    public WillMessage(String topic, byte[] payload, int qos, boolean retain) {
        this(topic, payload, qos, retain, 0L, 0L);
    }
}
