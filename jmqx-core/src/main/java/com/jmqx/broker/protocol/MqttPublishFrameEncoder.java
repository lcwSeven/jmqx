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
import io.netty.buffer.ByteBufAllocator;

import java.nio.charset.StandardCharsets;

/**
 * Direct wire-frame encoder for MQTT QoS 0 PUBLISH fan-out.
 *
 * <p>When a single QoS 0 message matches multiple local subscribers, encoding the wire frame
 * once and writing {@code retainedDuplicate()} per channel eliminates repeated Netty
 * {@code MqttEncoder} passes and intermediate {@code MqttPublishMessage} allocations.</p>
 */
public final class MqttPublishFrameEncoder {
    public static final int MAX_UTF8_TOPIC_BYTES = 0xFFFF;

    private MqttPublishFrameEncoder() {
    }

    /**
     * Encodes a QoS 0 MQTT PUBLISH wire frame without mutating {@code payload.readerIndex()}.
     */
    public static ByteBuf encodeQos0Publish(
        ByteBufAllocator allocator,
        String topic,
        ByteBuf payload,
        boolean retain,
        boolean mqtt5
    ) {
        if (topic == null) {
            throw new IllegalArgumentException("topic must not be null");
        }
        byte[] topicBytes = topic.getBytes(StandardCharsets.UTF_8);
        if (topicBytes.length > MAX_UTF8_TOPIC_BYTES) {
            throw new IllegalArgumentException("topic UTF-8 length exceeds 65535 bytes: " + topicBytes.length);
        }
        int payloadLen = payload == null ? 0 : payload.readableBytes();
        int variableHeaderLen = 2 + topicBytes.length + (mqtt5 ? 1 : 0);
        int remainingLength = variableHeaderLen + payloadLen;
        int fixedHeaderLen = 1 + encodedVariableIntSize(remainingLength);

        ByteBuf out = allocator.buffer(fixedHeaderLen + remainingLength);
        try {
            out.writeByte(0x30 | (retain ? 0x01 : 0x00));
            writeVariableByteInteger(out, remainingLength);
            out.writeShort(topicBytes.length);
            out.writeBytes(topicBytes);
            if (mqtt5) {
                // MQTT 5.0 requires Properties Length (0 = no properties) immediately after topic name.
                out.writeByte(0);
            }
            if (payloadLen > 0) {
                out.writeBytes(payload, payload.readerIndex(), payloadLen);
            }
            return out;
        } catch (Throwable throwable) {
            out.release();
            throw throwable;
        }
    }

    public static int encodedVariableIntSize(int value) {
        if (value < 128) {
            return 1;
        }
        if (value < 16_384) {
            return 2;
        }
        if (value < 2_097_152) {
            return 3;
        }
        return 4;
    }

    private static void writeVariableByteInteger(ByteBuf out, int value) {
        int remaining = value;
        do {
            int digit = remaining & 0x7F;
            remaining >>>= 7;
            if (remaining > 0) {
                digit |= 0x80;
            }
            out.writeByte(digit);
        } while (remaining > 0);
    }
}
