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

package com.jmqx.transport;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator;
import io.netty.util.AttributeKey;
import io.netty.util.ReferenceCountUtil;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The WebSocket endpoint pipeline of {@link NettyMqttEndpointServer}: exact handshake path with an
 * optional query string, explicit answers for other requests, frames up to the MQTT message limit and
 * reassembly of fragmented messages.
 */
class WebSocketPipelineTest {
    private static final AttributeKey<String> WS_USERNAME = AttributeKey.valueOf("jmqx.ws.username");

    @Test
    void shouldAcceptTheConfiguredPathWithAQueryStringAndRecordTheUsername() {
        EmbeddedChannel channel = newChannel();

        FullHttpResponse response = handshake(channel, "/mqtt?username=alice&token=x");
        assertEquals(HttpResponseStatus.SWITCHING_PROTOCOLS, response.status());
        assertEquals("mqtt", response.headers().get("Sec-WebSocket-Protocol"));
        assertEquals("alice", channel.attr(WS_USERNAME).get());
        channel.close();
    }

    @Test
    void shouldAnswerOtherRequestsInsteadOfLeavingThemUnanswered() {
        EmbeddedChannel channel = newChannel();

        assertEquals(HttpResponseStatus.NOT_FOUND, request(channel, "GET", "/other", false).status());
        // The handshake handler itself matches "/mqtt" by prefix; only the configured path is served.
        assertEquals(HttpResponseStatus.NOT_FOUND, request(channel, "GET", "/mqtt/other", false).status());
        assertEquals(HttpResponseStatus.NOT_FOUND, request(channel, "GET", "/mqtt-evilt", false).status());

        // The channel still serves a proper handshake afterwards (keep-alive after a 404).
        assertEquals(HttpResponseStatus.SWITCHING_PROTOCOLS, handshake(channel, "/mqtt").status());
        channel.close();

        // Plain HTTP on the WebSocket path itself is told to upgrade (and the connection is closed).
        EmbeddedChannel plain = newChannel();
        FullHttpResponse upgrade = request(plain, "POST", "/mqtt", false);
        assertEquals(HttpResponseStatus.UPGRADE_REQUIRED, upgrade.status());
        assertEquals("13", upgrade.headers().get("Sec-WebSocket-Version"));
        plain.checkException();
        plain.close();
    }

    @Test
    void shouldReassembleFragmentedBinaryMessagesBeforeTheMqttDecoder() {
        EmbeddedChannel channel = newChannel();
        assertEquals(HttpResponseStatus.SWITCHING_PROTOCOLS, handshake(channel, "/mqtt").status());

        byte[] packet = new byte[600];
        new Random(1).nextBytes(packet);
        byte[] first = new byte[100];
        byte[] second = new byte[200];
        byte[] third = new byte[300];
        System.arraycopy(packet, 0, first, 0, 100);
        System.arraycopy(packet, 100, second, 0, 200);
        System.arraycopy(packet, 300, third, 0, 300);
        // One MQTT packet, split into three WebSocket fragments (RFC 6455 §5.4).
        channel.writeInbound(clientFrame(0x2, false, first, 0x01020304));
        channel.writeInbound(clientFrame(0x0, false, second, 0x11223344));
        channel.writeInbound(clientFrame(0x0, true, third, 0x55667788));

        ByteBuf reassembled = channel.readInbound();
        assertNotNull(reassembled);
        byte[] seen = new byte[reassembled.readableBytes()];
        reassembled.readBytes(seen);
        reassembled.release();
        assertArrayEquals(packet, seen, "a fragmented message must reach the MQTT decoder as one buffer");
        assertNull(channel.readInbound());
        channel.close();
    }

    @Test
    void shouldAcceptFramesUpToTheMqttMessageLimit() {
        EmbeddedChannel channel = newChannel();
        assertEquals(HttpResponseStatus.SWITCHING_PROTOCOLS, handshake(channel, "/mqtt").status());

        // Larger than the 64 KiB default of the stock handler.
        byte[] packet = new byte[200 * 1024];
        new Random(2).nextBytes(packet);
        channel.writeInbound(clientFrame(0x2, true, packet, 0x0a0b0c0d));

        ByteBuf inbound = channel.readInbound();
        assertNotNull(inbound, "a 200 KiB frame was rejected");
        assertEquals(packet.length, inbound.readableBytes());
        inbound.release();
        assertNull(channel.readInbound());
        channel.close();
    }

    /** Builds the pipeline exactly as {@link NettyMqttEndpointServer} does for a WebSocket endpoint. */
    private static EmbeddedChannel newChannel() {
        return new EmbeddedChannel(
            new HttpServerCodec(),
            new HttpObjectAggregator(64 * 1024),
            new WebSocketHandshakeInfoHandler("/mqtt"),
            NettyMqttEndpointServer.newWebSocketProtocolHandler("/mqtt"),
            new WebSocketFrameAggregator(256 * 1024 + 64),
            new WebSocketFrameToByteBufDecoder()
        );
    }

    private static FullHttpResponse handshake(EmbeddedChannel channel, String uri) {
        return request(channel, "GET", uri, true);
    }

    private static FullHttpResponse request(EmbeddedChannel channel, String method, String uri, boolean upgrade) {
        DefaultFullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.valueOf(method), uri);
        request.headers().set(HttpHeaderNames.HOST, "broker");
        if (upgrade) {
            request.headers().set(HttpHeaderNames.UPGRADE, HttpHeaderValues.WEBSOCKET);
            request.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.UPGRADE);
            request.headers().set("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==");
            request.headers().set("Sec-WebSocket-Version", "13");
            request.headers().set("Sec-WebSocket-Protocol", "mqtt");
        }
        channel.writeInbound(request);
        EmbeddedChannel decoder = new EmbeddedChannel(new HttpClientCodec(), new HttpObjectAggregator(64 * 1024));
        FullHttpResponse response = null;
        Object outbound;
        while ((outbound = channel.readOutbound()) != null) {
            if (outbound instanceof ByteBuf encoded) {
                decoder.writeInbound(encoded);
            } else {
                ReferenceCountUtil.release(outbound);
            }
            Object decoded = decoder.readInbound();
            if (decoded instanceof FullHttpResponse full) {
                response = full;
            }
        }
        assertNotNull(response, "no HTTP response for " + method + " " + uri);
        decoder.finishAndReleaseAll();
        return response;
    }

    /** A masked client frame: opcode, FIN flag and payload. */
    private static ByteBuf clientFrame(int opcode, boolean fin, byte[] payload, int maskKey) {
        int length = payload.length;
        ByteBuf buffer = Unpooled.buffer(14 + length);
        buffer.writeByte((fin ? 0x80 : 0x00) | opcode);
        buffer.writeByte(0x80 | (length < 126 ? length : length < 65536 ? 126 : 127));
        if (length >= 126) {
            if (length < 65536) {
                buffer.writeShort(length);
            } else {
                buffer.writeLong(length);
            }
        }
        buffer.writeInt(maskKey);
        byte[] key = {(byte) (maskKey >>> 24), (byte) (maskKey >>> 16), (byte) (maskKey >>> 8), (byte) maskKey};
        byte[] masked = new byte[length];
        for (int i = 0; i < length; i++) {
            masked[i] = (byte) (payload[i] ^ key[i & 3]);
        }
        buffer.writeBytes(masked);
        return buffer;
    }
}
