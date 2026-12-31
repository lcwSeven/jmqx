package com.jmqx.store.qos;

/**
 * QoS 1 outbound inflight message model.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record Qos1InflightMessage(
    int packetId,
    String topic,
    byte[] payload,
    long lastSentAtMs,
    int retryCount
) {
}
