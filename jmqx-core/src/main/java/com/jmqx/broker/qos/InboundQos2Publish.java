package com.jmqx.broker.qos;

import io.netty.handler.codec.mqtt.MqttProperties;

/**
 * Staged inbound QoS 2 publish message (awaiting PUBREL).
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record InboundQos2Publish(
    String topic,
    byte[] payload,
    boolean retain,
    long expireAtMs,
    MqttProperties mqtt5Properties
) {
    public InboundQos2Publish(String topic, byte[] payload, boolean retain) {
        this(topic, payload, retain, 0L, MqttProperties.NO_PROPERTIES);
    }

}
