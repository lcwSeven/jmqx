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
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MqttPropertiesCodecTest {

    @Test
    void shouldRoundTripThePropertiesThatTravelWithAMessage() {
        MqttProperties original = new MqttProperties();
        original.add(new MqttProperties.IntegerProperty(MqttProperties.PAYLOAD_FORMAT_INDICATOR, 1));
        original.add(new MqttProperties.IntegerProperty(MqttProperties.PUBLICATION_EXPIRY_INTERVAL, 60));
        original.add(new MqttProperties.StringProperty(MqttProperties.CONTENT_TYPE, "application/json; charset=utf-8"));
        original.add(new MqttProperties.StringProperty(MqttProperties.RESPONSE_TOPIC, "replies/设备-1"));
        original.add(new MqttProperties.BinaryProperty(MqttProperties.CORRELATION_DATA, new byte[]{1, 2, 3, (byte) 0xff}));
        original.add(new MqttProperties.UserProperty("trace-id", "abc"));
        original.add(new MqttProperties.UserProperty("seq", "42"));

        MqttProperties decoded = MqttPropertiesCodec.decode(MqttPropertiesCodec.encode(original));

        assertEquals(1, ((MqttProperties.IntegerProperty) decoded.getProperty(MqttProperties.PAYLOAD_FORMAT_INDICATOR)).value());
        assertEquals(60, ((MqttProperties.IntegerProperty) decoded.getProperty(MqttProperties.PUBLICATION_EXPIRY_INTERVAL)).value());
        assertEquals("application/json; charset=utf-8", ((MqttProperties.StringProperty) decoded.getProperty(MqttProperties.CONTENT_TYPE)).value());
        assertEquals("replies/设备-1", ((MqttProperties.StringProperty) decoded.getProperty(MqttProperties.RESPONSE_TOPIC)).value());
        assertArrayEquals(new byte[]{1, 2, 3, (byte) 0xff}, ((MqttProperties.BinaryProperty) decoded.getProperty(MqttProperties.CORRELATION_DATA)).value());
        assertEquals(2, userPairs(decoded).size());
        assertEquals("abc", userPairs(decoded).get(0).value);
    }

    private static List<MqttProperties.StringPair> userPairs(MqttProperties properties) {
        List<MqttProperties.StringPair> pairs = new java.util.ArrayList<>();
        for (MqttProperties.MqttProperty<?> property : properties.listAll()) {
            if (property.propertyId() == MqttProperties.USER_PROPERTY) {
                Object value = property.value();
                if (value instanceof MqttProperties.StringPair pair) {
                    pairs.add(pair);
                } else {
                    pairs.addAll((List<MqttProperties.StringPair>) value);
                }
            }
        }
        return pairs;
    }

    @Test
    void shouldDropPropertiesThatDoNotBelongToAPersistedMessage() {
        MqttProperties original = new MqttProperties();
        original.add(new MqttProperties.IntegerProperty(MqttProperties.TOPIC_ALIAS, 3));
        original.add(new MqttProperties.IntegerProperty(MqttProperties.SUBSCRIPTION_IDENTIFIER, 9));

        byte[] encoded = MqttPropertiesCodec.encode(original);

        assertTrue(MqttPropertiesCodec.decode(encoded).isEmpty());
        assertNull(MqttPropertiesCodec.encode(null));
        assertNull(MqttPropertiesCodec.encode(MqttProperties.NO_PROPERTIES));
        assertSame(MqttProperties.NO_PROPERTIES, MqttPropertiesCodec.decode(null));
        assertSame(MqttProperties.NO_PROPERTIES, MqttPropertiesCodec.decode(new byte[]{0, 0}));
    }

    @Test
    void shouldRejectMalformedBytes() {
        // announces two properties but carries one
        assertNull(MqttPropertiesCodec.decode(new byte[]{0, 2, MqttProperties.CONTENT_TYPE, 0, 1, 'x'}));
        // unknown property id
        assertNull(MqttPropertiesCodec.decode(new byte[]{0, 1, 0x7f, 0, 0, 0, 1}));
        // string length beyond the buffer
        assertNull(MqttPropertiesCodec.decode(new byte[]{0, 1, MqttProperties.CONTENT_TYPE, 0x7f, 0}));
    }
}
