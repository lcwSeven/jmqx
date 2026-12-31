package com.jmqx.broker.qos;

/**
 * Staged inbound QoS 2 publish message (awaiting PUBREL).
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record InboundQos2Publish(String topic, byte[] payload, boolean retain) {
}
