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
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.buffer.UnpooledByteBufAllocator;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttDecoder;
import io.netty.handler.codec.mqtt.MqttEncoder;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MqttPublishFrameEncoderTest {

    @Test
    void shouldMatchNettyMqttEncoderByteForByteAcrossVersionsAndSizes() {
        byte[] empty = new byte[0];
        byte[] small = "hello-jmqx".getBytes(StandardCharsets.UTF_8);
        byte[] medium = new byte[200];
        Arrays.fill(medium, (byte) 'm');
        byte[] large = new byte[20_000];
        Arrays.fill(large, (byte) 'L');

        String[] topics = {"sensor/temp", "工厂/车间-1/温度"};
        byte[][] payloads = {empty, small, medium, large};
        boolean[] retains = {false, true};
        MqttVersion[] versions = {MqttVersion.MQTT_3_1_1, MqttVersion.MQTT_5};

        for (MqttVersion version : versions) {
            boolean mqtt5 = version == MqttVersion.MQTT_5;
            for (String topic : topics) {
                for (byte[] payloadBytes : payloads) {
                    for (boolean retain : retains) {
                        byte[] expected = encodeWithNetty(version, topic, payloadBytes, retain);
                        ByteBuf payloadBuf = Unpooled.wrappedBuffer(payloadBytes);
                        int initialReaderIndex = payloadBuf.readerIndex();
                        ByteBuf actualBuf = MqttPublishFrameEncoder.encodeQos0Publish(
                            UnpooledByteBufAllocator.DEFAULT,
                            topic,
                            payloadBuf,
                            retain,
                            mqtt5
                        );
                        try {
                            assertEquals(initialReaderIndex, payloadBuf.readerIndex());
                            byte[] actual = ByteBufUtil.getBytes(actualBuf);
                            assertArrayEquals(
                                expected,
                                actual,
                                "Mismatch for version=" + version + ", topic=" + topic
                                    + ", payloadLen=" + payloadBytes.length + ", retain=" + retain
                            );
                        } finally {
                            actualBuf.release();
                            payloadBuf.release();
                        }
                        assertEquals(0, actualBuf.refCnt());
                    }
                }
            }
        }
    }

    private static byte[] encodeWithNetty(MqttVersion version, String topic, byte[] payload, boolean retain) {
        EmbeddedChannel encoderChannel = new EmbeddedChannel(new MqttDecoder(), MqttEncoder.INSTANCE);
        try {
            if (version == MqttVersion.MQTT_5) {
                // Prime Netty's channel-level MQTT version attribute to MQTT 5.0
                MqttConnectMessage connect = MqttMessageBuilders.connect()
                    .protocolVersion(MqttVersion.MQTT_5)
                    .clientId("encoder-test")
                    .build();
                encoderChannel.writeOutbound(connect);
                ByteBuf connectFrame = encoderChannel.readOutbound();
                if (connectFrame != null) {
                    connectFrame.release();
                }
                // Decode a CONNECT inbound so MqttCodecUtil sets the channel version attribute for MqttEncoder
                EmbeddedChannel loopback = new EmbeddedChannel(new MqttDecoder(), MqttEncoder.INSTANCE);
                try {
                    byte[] rawConnect = encodeRawConnect(MqttVersion.MQTT_5);
                    loopback.writeInbound(Unpooled.wrappedBuffer(rawConnect));
                    MqttConnectMessage decodedConnect = loopback.readInbound();
                    if (decodedConnect != null) {
                        // no payload leak
                    }
                    MqttPublishMessage msg = MqttMessageBuilders.publish()
                        .topicName(topic)
                        .qos(MqttQoS.AT_MOST_ONCE)
                        .retained(retain)
                        .properties(MqttProperties.NO_PROPERTIES)
                        .payload(Unpooled.wrappedBuffer(payload))
                        .build();
                    loopback.writeOutbound(msg);
                    ByteBuf frame = loopback.readOutbound();
                    try {
                        return ByteBufUtil.getBytes(frame);
                    } finally {
                        frame.release();
                    }
                } finally {
                    loopback.finishAndReleaseAll();
                }
            }
            MqttPublishMessage msg = MqttMessageBuilders.publish()
                .topicName(topic)
                .qos(MqttQoS.AT_MOST_ONCE)
                .retained(retain)
                .payload(Unpooled.wrappedBuffer(payload))
                .build();
            encoderChannel.writeOutbound(msg);
            ByteBuf frame = encoderChannel.readOutbound();
            try {
                return ByteBufUtil.getBytes(frame);
            } finally {
                frame.release();
            }
        } finally {
            encoderChannel.finishAndReleaseAll();
        }
    }

    private static byte[] encodeRawConnect(MqttVersion version) {
        EmbeddedChannel ch = new EmbeddedChannel(MqttEncoder.INSTANCE);
        try {
            ch.writeOutbound(MqttMessageBuilders.connect()
                .protocolVersion(version)
                .clientId("c1")
                .build());
            ByteBuf buf = ch.readOutbound();
            try {
                return ByteBufUtil.getBytes(buf);
            } finally {
                buf.release();
            }
        } finally {
            ch.finishAndReleaseAll();
        }
    }

    @Test
    void shouldEncodeSubscribeWithNettyEncoderWithoutIndexOutOfBounds() {
        for (MqttVersion version : new MqttVersion[]{MqttVersion.MQTT_3_1_1, MqttVersion.MQTT_5}) {
            EmbeddedChannel ch = new EmbeddedChannel(MqttEncoder.INSTANCE);
            try {
                ch.writeOutbound(MqttMessageBuilders.connect()
                    .protocolVersion(version)
                    .clientId("sub-regression-" + version.name())
                    .cleanSession(true)
                    .build());
                ByteBuf connBuf = ch.readOutbound();
                if (connBuf != null) {
                    connBuf.release();
                }

                ch.writeOutbound(MqttMessageBuilders.subscribe()
                    .messageId(1)
                    .addSubscription(MqttQoS.AT_LEAST_ONCE, "cluster/test/#")
                    .build());
                ByteBuf subBuf = ch.readOutbound();
                try {
                    assertEquals(true, subBuf != null && subBuf.readableBytes() > 0,
                        "Expected non-empty SUBSCRIBE frame for " + version);
                } finally {
                    if (subBuf != null) {
                        subBuf.release();
                    }
                }
            } finally {
                ch.finishAndReleaseAll();
            }
        }
    }
}
