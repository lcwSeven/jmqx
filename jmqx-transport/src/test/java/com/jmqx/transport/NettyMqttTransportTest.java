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

import com.jmqx.common.BrokerProperties;
import com.jmqx.protocol.BrokerMessageHandler;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.timeout.IdleStateEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NettyMqttTransportTest {

    @Test
    void shouldTrackConnectionMetricsWithoutGoingNegative() {
        ConnectionMetrics metrics = new ConnectionMetrics();
        assertEquals(0, metrics.getActiveConnections());

        metrics.onConnected();
        metrics.onConnected();
        assertEquals(2, metrics.getActiveConnections());

        metrics.onDisconnected();
        metrics.onDisconnected();
        metrics.onDisconnected();
        assertEquals(0, metrics.getActiveConnections());

        metrics.addInboundBytes(128);
        metrics.addInboundBytes(0);
        metrics.addInboundBytes(-50);
        metrics.addOutboundBytes(256);
        metrics.addOutboundBytes(-10);
        assertEquals(128L, metrics.getInboundBytes());
        assertEquals(256L, metrics.getOutboundBytes());
    }

    @Test
    void shouldHandleChannelLifecycleIdleTimeoutWritabilityAndSingleDisconnectOnError() {
        ConnectionMetrics metrics = new ConnectionMetrics();
        AtomicInteger messages = new AtomicInteger();
        AtomicInteger disconnects = new AtomicInteger();
        AtomicInteger writabilityChanges = new AtomicInteger();

        BrokerMessageHandler recordingHandler = new BrokerMessageHandler() {
            @Override
            public void onMessage(ChannelHandlerContext ctx, MqttMessage message) {
                messages.incrementAndGet();
            }

            @Override
            public void onDisconnect(Channel channel) {
                disconnects.incrementAndGet();
            }

            @Override
            public void onWritabilityChanged(Channel channel) {
                writabilityChanges.incrementAndGet();
            }
        };

        EmbeddedChannel channel = new EmbeddedChannel(new NettyMqttChannelHandler(recordingHandler, metrics));
        assertEquals(1, metrics.getActiveConnections());

        ByteBuf payload = Unpooled.copiedBuffer("hello", StandardCharsets.UTF_8);
        MqttMessage publish = MqttMessageBuilders.publish()
            .topicName("sensors/a")
            .qos(MqttQoS.AT_MOST_ONCE)
            .payload(payload)
            .build();
        channel.writeInbound(publish);
        assertEquals(1, messages.get());
        assertEquals(5L, metrics.getInboundBytes());

        channel.pipeline().fireChannelWritabilityChanged();
        assertEquals(1, writabilityChanges.get());

        // WRITER_IDLE should leave the channel open; READER_IDLE should close it.
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.WRITER_IDLE_STATE_EVENT);
        assertTrue(channel.isOpen());
        channel.pipeline().fireUserEventTriggered(IdleStateEvent.READER_IDLE_STATE_EVENT);
        assertFalse(channel.isOpen());
        assertEquals(0, metrics.getActiveConnections());
        assertEquals(1, disconnects.get());

        // Verify exceptionCaught triggers disconnect exactly once via channelInactive.
        AtomicInteger errorDisconnects = new AtomicInteger();
        EmbeddedChannel errorChannel = new EmbeddedChannel(new NettyMqttChannelHandler(new BrokerMessageHandler() {
            @Override
            public void onMessage(ChannelHandlerContext ctx, MqttMessage message) {
            }

            @Override
            public void onDisconnect(Channel ch) {
                errorDisconnects.incrementAndGet();
            }
        }, new ConnectionMetrics()));
        errorChannel.pipeline().fireExceptionCaught(new IllegalStateException("boom"));
        assertFalse(errorChannel.isOpen());
        assertEquals(1, errorDisconnects.get());
    }

    @Test
    void shouldEncodeAndDecodeBinaryWebSocketFrames() {
        byte[] data = "mqtt-over-ws".getBytes(StandardCharsets.UTF_8);
        EmbeddedChannel channel = new EmbeddedChannel(
            new WebSocketFrameToByteBufDecoder(),
            new ByteBufToWebSocketFrameEncoder()
        );

        assertTrue(channel.writeInbound(new BinaryWebSocketFrame(Unpooled.wrappedBuffer(data))));
        ByteBuf decoded = channel.readInbound();
        assertNotNull(decoded);
        byte[] decodedBytes = new byte[decoded.readableBytes()];
        decoded.readBytes(decodedBytes);
        decoded.release();
        assertArrayEquals(data, decodedBytes);

        assertTrue(channel.writeOutbound(Unpooled.wrappedBuffer(data)));
        BinaryWebSocketFrame encoded = channel.readOutbound();
        assertNotNull(encoded);
        byte[] encodedBytes = new byte[encoded.content().readableBytes()];
        encoded.content().readBytes(encodedBytes);
        encoded.release();
        assertArrayEquals(data, encodedBytes);

        channel.finishAndReleaseAll();
    }

    @Test
    void shouldFailFastOnInvalidTlsConfiguration(@TempDir Path tempDir) throws Exception {
        BrokerProperties missing = new BrokerProperties();
        assertThrows(IllegalStateException.class, () -> TlsSslContextProvider.buildServerSslContext(missing));

        Path certFile = tempDir.resolve("cert.pem");
        Path keyFile = tempDir.resolve("key.pem");
        BrokerProperties missingCert = new BrokerProperties();
        missingCert.setTlsCertChainFile(certFile.toString());
        missingCert.setTlsPrivateKeyFile(keyFile.toString());
        assertThrows(IllegalStateException.class, () -> TlsSslContextProvider.buildServerSslContext(missingCert));

        Files.writeString(certFile, "not-a-cert", StandardCharsets.UTF_8);
        assertThrows(IllegalStateException.class, () -> TlsSslContextProvider.buildServerSslContext(missingCert));

        Files.writeString(keyFile, "not-a-key", StandardCharsets.UTF_8);
        assertThrows(IllegalStateException.class, () -> TlsSslContextProvider.buildServerSslContext(missingCert));
    }

    @Test
    void shouldAcceptMqttConnectOnLoopbackEndpointAndIgnoreDisabledEndpoint() throws Exception {
        BrokerProperties properties = new BrokerProperties();
        ConnectionMetrics metrics = new ConnectionMetrics();

        NettyMqttEndpointServer disabled = new NettyMqttEndpointServer(
            properties,
            new BrokerMessageHandler() {
                @Override
                public void onMessage(ChannelHandlerContext ctx, MqttMessage message) {
                }

                @Override
                public void onDisconnect(Channel channel) {
                }
            },
            metrics,
            new NettyMqttEndpointServer.EndpointSpec(false, "127.0.0.1", 0, false, false, null, "mqtt", "MQTT-DISABLED")
        );
        disabled.start();
        disabled.stop();

        int port;
        try (ServerSocket probe = new ServerSocket(0)) {
            port = probe.getLocalPort();
        }
        CountDownLatch messageLatch = new CountDownLatch(1);
        CountDownLatch disconnectLatch = new CountDownLatch(1);
        AtomicReference<String> receivedClientId = new AtomicReference<>();

        NettyMqttEndpointServer server = new NettyMqttEndpointServer(
            properties,
            new BrokerMessageHandler() {
                @Override
                public void onMessage(ChannelHandlerContext ctx, MqttMessage message) {
                    if (message instanceof MqttConnectMessage connect) {
                        receivedClientId.set(connect.payload().clientIdentifier());
                        messageLatch.countDown();
                    }
                }

                @Override
                public void onDisconnect(Channel channel) {
                    disconnectLatch.countDown();
                }
            },
            metrics,
            new NettyMqttEndpointServer.EndpointSpec(true, "127.0.0.1", port, false, false, null, "mqtt", "MQTT-TEST")
        );

        server.start();
        try {
            // MQTT 3.1.1 CONNECT with cleanSession=true, keepAlive=60, clientId="test"
            byte[] connectPacket = new byte[] {
                0x10, 0x10,
                0x00, 0x04, 'M', 'Q', 'T', 'T',
                0x04, 0x02, 0x00, 0x3C,
                0x00, 0x04, 't', 'e', 's', 't'
            };
            try (Socket socket = new Socket("127.0.0.1", port)) {
                OutputStream out = socket.getOutputStream();
                out.write(connectPacket);
                out.flush();
                assertTrue(messageLatch.await(3, TimeUnit.SECONDS), "expected MQTT CONNECT frame");
                assertEquals("test", receivedClientId.get());
                assertTrue(metrics.getActiveConnections() >= 1);
            }
            assertTrue(disconnectLatch.await(3, TimeUnit.SECONDS), "expected disconnect callback");
        } finally {
            server.stop();
        }
    }
}
