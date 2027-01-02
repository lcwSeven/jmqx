package com.jmqx.store.qos;

import io.netty.handler.codec.mqtt.MqttProperties;

/**
 * QoS 2 inbound inflight message model.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record Qos2InboundInflightMessage(
    int packetId,
    String topic,
    byte[] payload,
    boolean retain,
    byte state,
    long expireAtMs,
    MqttProperties mqtt5Properties
) {
    public Qos2InboundInflightMessage {
        state = Qos2InboundState.fromCode(state).code();
        mqtt5Properties = mqtt5Properties == null ? MqttProperties.NO_PROPERTIES : mqtt5Properties;
    }

    /** Message without expiry and without MQTT 5 properties. */
    public Qos2InboundInflightMessage(int packetId, String topic, byte[] payload, boolean retain, byte state) {
        this(packetId, topic, payload, retain, state, 0L, MqttProperties.NO_PROPERTIES);
    }

    public static Qos2InboundInflightMessage waitingPubRel(
        int packetId,
        String topic,
        byte[] payload,
        boolean retain
    ) {
        return waitingPubRel(packetId, topic, payload, retain, 0L, MqttProperties.NO_PROPERTIES);
    }

    public static Qos2InboundInflightMessage waitingPubRel(
        int packetId,
        String topic,
        byte[] payload,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        return new Qos2InboundInflightMessage(
            packetId, topic, payload, retain, Qos2InboundState.WAIT_PUBREL.code(), expireAtMs, mqtt5Properties
        );
    }

    public Qos2InboundState inboundState() {
        return Qos2InboundState.fromCode(state);
    }

    public Qos2InboundInflightMessage toCompleted() {
        return new Qos2InboundInflightMessage(
            packetId, topic, payload, retain, Qos2InboundState.COMPLETED.code(), expireAtMs, mqtt5Properties
        );
    }
}
