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
