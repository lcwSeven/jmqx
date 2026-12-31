package com.jmqx.store.qos;

/**
 * QoS 2 outbound inflight message model.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record Qos2OutboundInflightMessage(
    int packetId,
    String topic,
    byte[] payload,
    int state,
    long lastSentAtMs
) {
}
