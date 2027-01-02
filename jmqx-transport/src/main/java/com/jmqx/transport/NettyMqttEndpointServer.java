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
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.websocketx.WebSocketDecoderConfig;
import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolConfig;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.codec.mqtt.MqttDecoder;
import io.netty.handler.codec.mqtt.MqttEncoder;
import io.netty.handler.flush.FlushConsolidationHandler;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.AttributeKey;

import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Unified MQTT ingress server supporting MQTT, MQTTS, WS, and WSS endpoints.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public class NettyMqttEndpointServer {
    private static final Logger LOG = Logger.getLogger(NettyMqttEndpointServer.class.getName());
    private static final int MAX_MQTT_MESSAGE_SIZE = 256 * 1024;
    /** A WebSocket frame carries one MQTT packet, so it may be as large as the largest accepted packet. */
    private static final int MAX_WEBSOCKET_FRAME_PAYLOAD_SIZE = MAX_MQTT_MESSAGE_SIZE + 64;
    private static final int FLUSH_CONSOLIDATION_EXPLICIT_FLUSH_AFTER = 256;
    private static final int DEFAULT_SO_BACKLOG = 65_535;
    private static final int WRITE_BUFFER_LOW_WATER_MARK = 32 * 1024;
    private static final int WRITE_BUFFER_HIGH_WATER_MARK = 64 * 1024;
    private static final String WS_SUB_PROTOCOLS = "mqtt,mqttv3.1,mqttv3.1.1";
    private static final AttributeKey<String> CONNECTION_TYPE = AttributeKey.valueOf("jmqx.connectionType");

    private final BrokerProperties properties;
    private final BrokerMessageHandler brokerMessageHandler;
    private final ConnectionMetrics connectionMetrics;
    private final EndpointSpec endpointSpec;
    private final EventLoopGroup sharedBossGroup;
    private final EventLoopGroup sharedWorkerGroup;
    private final boolean ownsEventLoops;

    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private Channel serverChannel;

    public NettyMqttEndpointServer(
        BrokerProperties properties,
        BrokerMessageHandler brokerMessageHandler,
        ConnectionMetrics connectionMetrics,
        EndpointSpec endpointSpec
    ) {
        this(properties, brokerMessageHandler, connectionMetrics, endpointSpec, null, null);
    }

    public NettyMqttEndpointServer(
        BrokerProperties properties,
        BrokerMessageHandler brokerMessageHandler,
        ConnectionMetrics connectionMetrics,
        EndpointSpec endpointSpec,
        EventLoopGroup sharedBossGroup,
        EventLoopGroup sharedWorkerGroup
    ) {
        this.properties = properties;
        this.brokerMessageHandler = brokerMessageHandler;
        this.connectionMetrics = connectionMetrics;
        this.endpointSpec = endpointSpec;
        this.sharedBossGroup = sharedBossGroup;
        this.sharedWorkerGroup = sharedWorkerGroup;
        this.ownsEventLoops = (sharedBossGroup == null || sharedWorkerGroup == null);
    }

    public synchronized void start() throws InterruptedException {
        if (!endpointSpec.enabled()) {
            return;
        }
        if (serverChannel != null && serverChannel.isActive()) {
            return;
        }

        SslContext sslContext = null;
        if (endpointSpec.tlsEnabled()) {
            sslContext = TlsSslContextProvider.buildServerSslContext(properties);
        }

        NettyTransportSupport.TransportMode transportMode = NettyTransportSupport.resolveMode();
        if (ownsEventLoops) {
            int workerThreads = Math.max(properties.getWorkerThreads(), 0);
            String prefix = "jmqx-" + endpointSpec.connectionType();
            bossGroup = NettyTransportSupport.newEventLoopGroup(transportMode, properties.getBossThreads(), prefix + "-boss");
            workerGroup = NettyTransportSupport.newEventLoopGroup(transportMode, workerThreads, prefix + "-io");
        } else {
            bossGroup = sharedBossGroup;
            workerGroup = sharedWorkerGroup;
        }
        int readerIdleSeconds = Math.max(properties.getReaderIdleSeconds(), 0);

        String wsPath = endpointSpec.websocket() ? normalizePath(endpointSpec.websocketPath()) : null;
        SslContext finalSslContext = sslContext;
        ServerBootstrap bootstrap = new ServerBootstrap()
            .group(bossGroup, workerGroup)
            .channel(NettyTransportSupport.serverSocketChannelClass(transportMode))
            .option(ChannelOption.SO_BACKLOG, DEFAULT_SO_BACKLOG)
            .option(ChannelOption.SO_REUSEADDR, true)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childOption(ChannelOption.SO_KEEPALIVE, true)
            .childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
            .childOption(
                ChannelOption.WRITE_BUFFER_WATER_MARK,
                new WriteBufferWaterMark(WRITE_BUFFER_LOW_WATER_MARK, WRITE_BUFFER_HIGH_WATER_MARK)
            )
            .childHandler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    ch.attr(CONNECTION_TYPE).set(endpointSpec.connectionType());
                    if (finalSslContext != null) {
                        ch.pipeline().addLast("ssl", finalSslContext.newHandler(ch.alloc()));
                    }
                    ch.pipeline().addLast("idle-state", new IdleStateHandler(readerIdleSeconds, 0, 0));

                    if (endpointSpec.websocket()) {
                        ch.pipeline()
                            .addLast("http-codec", new HttpServerCodec())
                            .addLast("http-aggregator", new HttpObjectAggregator(64 * 1024))
                            .addLast("ws-handshake-info", new WebSocketHandshakeInfoHandler(wsPath))
                            .addLast("ws-protocol", newWebSocketProtocolHandler(wsPath))
                            // MQTT packets may arrive as fragmented WebSocket messages (RFC 6455 §5.4);
                            // reassemble them before handing the bytes to the MQTT decoder.
                            .addLast("ws-frame-aggregator", new WebSocketFrameAggregator(MAX_WEBSOCKET_FRAME_PAYLOAD_SIZE))
                            .addLast("ws-frame-decoder", new WebSocketFrameToByteBufDecoder())
                            .addLast("mqtt-decoder", new MqttDecoder(MAX_MQTT_MESSAGE_SIZE))
                            .addLast("ws-frame-encoder", new ByteBufToWebSocketFrameEncoder())
                            .addLast("mqtt-encoder", MqttEncoder.INSTANCE)
                            .addLast("flush-consolidation", new FlushConsolidationHandler(
                                FLUSH_CONSOLIDATION_EXPLICIT_FLUSH_AFTER,
                                true
                            ))
                            .addLast("mqtt-handler", new NettyMqttChannelHandler(brokerMessageHandler, connectionMetrics));
                        return;
                    }

                    ch.pipeline()
                        .addLast("mqtt-decoder", new MqttDecoder(MAX_MQTT_MESSAGE_SIZE))
                        .addLast("mqtt-encoder", MqttEncoder.INSTANCE)
                        .addLast("flush-consolidation", new FlushConsolidationHandler(
                            FLUSH_CONSOLIDATION_EXPLICIT_FLUSH_AFTER,
                            true
                        ))
                        .addLast("mqtt-handler", new NettyMqttChannelHandler(brokerMessageHandler, connectionMetrics));
                }
            });

        serverChannel = bootstrap.bind(endpointSpec.host(), endpointSpec.port()).sync().channel();
        LOG.info(() -> "[" + endpointSpec.logName() + "] started on " + endpointSpec.host() + ":" + endpointSpec.port()
            + (endpointSpec.websocket() ? ", path=" + wsPath : "")
            + ", transport=" + transportMode
            + ", sharedEventLoop=" + (!ownsEventLoops)
            + ", readerIdleSeconds=" + readerIdleSeconds);
    }

    public synchronized void stop() {
        if (serverChannel != null) {
            serverChannel.close();
            serverChannel = null;
            LOG.info("[" + endpointSpec.logName() + "] channel closed");
        }
        if (ownsEventLoops) {
            // No quiet period: the default one keeps the event loop threads (and so a non-exiting JVM)
            // alive 2s longer.
            if (workerGroup != null) {
                workerGroup.shutdownGracefully(0L, 5L, TimeUnit.SECONDS);
                LOG.info("[" + endpointSpec.logName() + "] worker group stopped");
            }
            if (bossGroup != null) {
                bossGroup.shutdownGracefully(0L, 5L, TimeUnit.SECONDS);
                LOG.info("[" + endpointSpec.logName() + "] boss group stopped");
            }
        }
        workerGroup = null;
        bossGroup = null;
    }

    /**
     * The handshake accepts the configured path with a query string ({@code /mqtt?username=...}); the path
     * itself is matched exactly by {@link WebSocketHandshakeInfoHandler}. The stock 3-argument constructor
     * would cap frames at 64 KiB, well below the MQTT message limit.
     */
    static WebSocketServerProtocolHandler newWebSocketProtocolHandler(String wsPath) {
        return new WebSocketServerProtocolHandler(WebSocketServerProtocolConfig.newBuilder()
            .websocketPath(wsPath)
            .checkStartsWith(true)
            .subprotocols(WS_SUB_PROTOCOLS)
            .decoderConfig(WebSocketDecoderConfig.newBuilder()
                .maxFramePayloadLength(MAX_WEBSOCKET_FRAME_PAYLOAD_SIZE)
                .allowExtensions(true)
                .build())
            .build());
    }

    private String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/mqtt";
        }
        if (path.startsWith("/")) {
            return path;
        }
        return "/" + path;
    }

    /**
     * Endpoint descriptor configuration.
     *
     * @author liucaiwen
     * @date 2026/4/7
     */
    public record EndpointSpec(
        boolean enabled,
        String host,
        int port,
        boolean tlsEnabled,
        boolean websocket,
        String websocketPath,
        String connectionType,
        String logName
    ) {
    }
}
