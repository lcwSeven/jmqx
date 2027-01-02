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

package com.jmqx.store.codec;

import io.netty.handler.codec.mqtt.MqttProperties;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Compact binary form of the MQTT 5 properties that travel with an application message (payload format
 * indicator, message expiry, content type, response topic, correlation data, user properties), used when
 * such a message is persisted (offline queue, inbound QoS 2 state). Connection-scoped properties such as
 * topic alias or subscription identifier are not covered.
 *
 * <p>Layout: {@code [u16 count] ( [u8 id] [value] )*} where a value is {@code u32} for integers,
 * {@code u16 length + UTF-8} for strings, {@code u32 length + bytes} for binaries and two strings in a
 * row for user properties.</p>
 *
 * @author liucaiwen
 */
public final class MqttPropertiesCodec {
    private static final int MAX_PROPERTIES = 1024;
    private static final int MAX_STRING_BYTES = 1 << 20;

    private MqttPropertiesCodec() {
    }

    /** Null when there is nothing to persist. */
    public static byte[] encode(MqttProperties properties) {
        if (properties == null || properties.isEmpty()) {
            return null;
        }
        Collection<? extends MqttProperties.MqttProperty> all = properties.listAll();
        ByteBuffer buffer = ByteBuffer.allocate(sizeOf(all));
        buffer.putShort((short) 0);
        int written = 0;
        for (MqttProperties.MqttProperty property : all) {
            if (written >= MAX_PROPERTIES) {
                break;
            }
            written++;
            buffer.put((byte) property.propertyId());
            switch (property.propertyId()) {
                case MqttProperties.PAYLOAD_FORMAT_INDICATOR, MqttProperties.PUBLICATION_EXPIRY_INTERVAL -> buffer.putInt(
                    ((Number) property.value()).intValue());
                case MqttProperties.CONTENT_TYPE, MqttProperties.RESPONSE_TOPIC -> putString(buffer, (String) property.value());
                case MqttProperties.CORRELATION_DATA -> putBytes(buffer, (byte[]) property.value());
                case MqttProperties.USER_PROPERTY -> {
                    // Netty keeps a single user property as UserProperty and folds further ones into UserProperties.
                    List<MqttProperties.StringPair> pairs = userPairs(property);
                    for (int i = 0; i < pairs.size(); i++) {
                        if (i > 0) {
                            buffer.put((byte) MqttProperties.USER_PROPERTY);
                            written++;
                        }
                        putString(buffer, pairs.get(i).key);
                        putString(buffer, pairs.get(i).value);
                    }
                }
                default -> {
                    // Unsupported for persistence: drop the property and the id byte written above.
                    written--;
                    buffer.position(buffer.position() - 1);
                }
            }
        }
        buffer.putShort(0, (short) written);
        buffer.flip();
        byte[] encoded = new byte[buffer.remaining()];
        buffer.get(encoded);
        return encoded;
    }

    /** {@link MqttProperties#NO_PROPERTIES} for empty input; null when the bytes are malformed. */
    public static MqttProperties decode(byte[] raw) {
        if (raw == null || raw.length < 2) {
            return MqttProperties.NO_PROPERTIES;
        }
        try {
            ByteBuffer buffer = ByteBuffer.wrap(raw);
            int count = buffer.getShort() & 0xFFFF;
            if (count == 0) {
                return MqttProperties.NO_PROPERTIES;
            }
            if (count > MAX_PROPERTIES) {
                return null;
            }
            List<MqttProperties.MqttProperty> decoded = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                if (!buffer.hasRemaining()) {
                    return null;
                }
                int id = buffer.get() & 0xFF;
                switch (id) {
                    case MqttProperties.PAYLOAD_FORMAT_INDICATOR, MqttProperties.PUBLICATION_EXPIRY_INTERVAL -> decoded.add(
                        new MqttProperties.IntegerProperty(id, buffer.getInt()));
                    case MqttProperties.CONTENT_TYPE, MqttProperties.RESPONSE_TOPIC -> decoded.add(
                        new MqttProperties.StringProperty(id, getString(buffer)));
                    case MqttProperties.CORRELATION_DATA -> decoded.add(
                        new MqttProperties.BinaryProperty(id, getBytes(buffer)));
                    case MqttProperties.USER_PROPERTY -> {
                        String key = getString(buffer);
                        String value = getString(buffer);
                        if (key == null || value == null) {
                            return null;
                        }
                        decoded.add(new MqttProperties.UserProperty(key, value));
                    }
                    default -> {
                        return null;
                    }
                }
            }
            if (decoded.size() != count) {
                return null;
            }
            MqttProperties properties = new MqttProperties();
            decoded.forEach(properties::add);
            return properties;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static int sizeOf(Collection<? extends MqttProperties.MqttProperty> properties) {
        int size = 2;
        for (MqttProperties.MqttProperty property : properties) {
            size += 1;
            switch (property.propertyId()) {
                case MqttProperties.CONTENT_TYPE, MqttProperties.RESPONSE_TOPIC -> size += 2 + utf8Length((String) property.value());
                case MqttProperties.CORRELATION_DATA -> size += 4 + ((byte[]) property.value()).length;
                case MqttProperties.USER_PROPERTY -> {
                    for (MqttProperties.StringPair pair : userPairs(property)) {
                        size += 1 + 4 + utf8Length(pair.key) + utf8Length(pair.value);
                    }
                    size -= 1;
                }
                default -> size += 4;
            }
        }
        return size;
    }

    @SuppressWarnings("unchecked")
    private static List<MqttProperties.StringPair> userPairs(MqttProperties.MqttProperty<?> property) {
        Object value = property.value();
        if (value instanceof MqttProperties.StringPair pair) {
            return List.of(pair);
        }
        return (List<MqttProperties.StringPair>) value;
    }

    private static int utf8Length(String value) {
        return value == null ? 0 : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static void putString(ByteBuffer buffer, String value) {
        byte[] bytes = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
        buffer.putShort((short) bytes.length);
        buffer.put(bytes);
    }

    private static String getString(ByteBuffer buffer) {
        int length = buffer.getShort() & 0xFFFF;
        if (length > buffer.remaining() || length > MAX_STRING_BYTES) {
            throw new IllegalArgumentException("string property length " + length);
        }
        byte[] bytes = new byte[length];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void putBytes(ByteBuffer buffer, byte[] value) {
        byte[] bytes = value == null ? new byte[0] : value;
        buffer.putInt(bytes.length);
        buffer.put(bytes);
    }

    private static byte[] getBytes(ByteBuffer buffer) {
        int length = buffer.getInt();
        if (length < 0 || length > buffer.remaining()) {
            throw new IllegalArgumentException("binary property length " + length);
        }
        byte[] bytes = new byte[length];
        buffer.get(bytes);
        return bytes;
    }
}
