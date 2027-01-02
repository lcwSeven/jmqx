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

package com.jmqx.broker.protocol;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.mqtt.MqttFixedHeader;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageIdVariableHeader;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPubReplyMessageVariableHeader;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttPublishVariableHeader;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttReasonCodeAndPropertiesVariableHeader;

/**
 * Utility for building and parsing MQTT packets.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public final class MqttPacketFactory {
    private MqttPacketFactory() {
    }

    public static MqttPublishMessage buildQos0PublishMessage(String topic, ByteBuf payload, boolean retain) {
        return buildQos0PublishMessage(topic, payload, retain, MqttProperties.NO_PROPERTIES);
    }

    public static MqttPublishMessage buildQos0PublishMessage(
        String topic,
        ByteBuf payload,
        boolean retain,
        MqttProperties properties
    ) {
        return new MqttPublishMessage(
            new MqttFixedHeader(MqttMessageType.PUBLISH, false, MqttQoS.AT_MOST_ONCE, retain, 0),
            new MqttPublishVariableHeader(topic, 0, safeProperties(properties)),
            payload == null ? Unpooled.EMPTY_BUFFER : payload
        );
    }

    public static MqttPublishMessage buildQos1PublishMessage(String topic, byte[] payload, int packetId, boolean dup) {
        return buildQos1PublishMessage(topic, Unpooled.wrappedBuffer(payload), packetId, dup, false, MqttProperties.NO_PROPERTIES);
    }

    public static MqttPublishMessage buildQos1PublishMessage(String topic, ByteBuf payload, int packetId, boolean dup) {
        return buildQos1PublishMessage(topic, payload, packetId, dup, false, MqttProperties.NO_PROPERTIES);
    }

    public static MqttPublishMessage buildQos1PublishMessage(
        String topic,
        ByteBuf payload,
        int packetId,
        boolean dup,
        boolean retain,
        MqttProperties properties
    ) {
        return new MqttPublishMessage(
            new MqttFixedHeader(MqttMessageType.PUBLISH, dup, MqttQoS.AT_LEAST_ONCE, retain, 0),
            new MqttPublishVariableHeader(topic, packetId, safeProperties(properties)),
            payload == null ? Unpooled.EMPTY_BUFFER : payload
        );
    }

    public static MqttPublishMessage buildQos2PublishMessage(String topic, byte[] payload, int packetId, boolean dup) {
        return buildQos2PublishMessage(topic, Unpooled.wrappedBuffer(payload), packetId, dup, false, MqttProperties.NO_PROPERTIES);
    }

    public static MqttPublishMessage buildQos2PublishMessage(String topic, ByteBuf payload, int packetId, boolean dup) {
        return buildQos2PublishMessage(topic, payload, packetId, dup, false, MqttProperties.NO_PROPERTIES);
    }

    public static MqttPublishMessage buildQos2PublishMessage(
        String topic,
        ByteBuf payload,
        int packetId,
        boolean dup,
        boolean retain,
        MqttProperties properties
    ) {
        return new MqttPublishMessage(
            new MqttFixedHeader(MqttMessageType.PUBLISH, dup, MqttQoS.EXACTLY_ONCE, retain, 0),
            new MqttPublishVariableHeader(topic, packetId, safeProperties(properties)),
            payload == null ? Unpooled.EMPTY_BUFFER : payload
        );
    }

    public static MqttMessage buildPubRecMessage(int packetId) {
        return new MqttMessage(
            new MqttFixedHeader(MqttMessageType.PUBREC, false, MqttQoS.AT_MOST_ONCE, false, 0),
            MqttMessageIdVariableHeader.from(packetId)
        );
    }

    public static MqttMessage buildPubRelMessage(int packetId) {
        return new MqttMessage(
            new MqttFixedHeader(MqttMessageType.PUBREL, false, MqttQoS.AT_LEAST_ONCE, false, 0),
            MqttMessageIdVariableHeader.from(packetId)
        );
    }

    public static MqttMessage buildPubCompMessage(int packetId) {
        return new MqttMessage(
            new MqttFixedHeader(MqttMessageType.PUBCOMP, false, MqttQoS.AT_MOST_ONCE, false, 0),
            MqttMessageIdVariableHeader.from(packetId)
        );
    }

    /** MQTT 5.0 PUBCOMP carrying a reason code (0x92 for an unknown packet id). */
    public static MqttMessage buildMqtt5PubComp(int packetId, byte reasonCode) {
        return new MqttMessage(
            new MqttFixedHeader(MqttMessageType.PUBCOMP, false, MqttQoS.AT_MOST_ONCE, false, 0),
            new MqttPubReplyMessageVariableHeader(packetId, reasonCode, MqttProperties.NO_PROPERTIES)
        );
    }

    public static MqttMessage buildMqtt5Disconnect(byte reasonCode) {
        return new MqttMessage(
            new MqttFixedHeader(MqttMessageType.DISCONNECT, false, MqttQoS.AT_MOST_ONCE, false, 0),
            new MqttReasonCodeAndPropertiesVariableHeader(reasonCode, MqttProperties.NO_PROPERTIES)
        );
    }

    public static Integer extractPacketId(MqttMessage message) {
        if (message == null) {
            return null;
        }
        if (message.variableHeader() instanceof MqttMessageIdVariableHeader messageIdVariableHeader) {
            return messageIdVariableHeader.messageId();
        }
        return null;
    }

    private static MqttProperties safeProperties(MqttProperties properties) {
        return properties == null ? MqttProperties.NO_PROPERTIES : properties;
    }
}
