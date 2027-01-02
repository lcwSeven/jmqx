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

package com.jmqx.cluster.netty;

import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataLogApplier;
import com.jmqx.cluster.MetadataReplicator;
import com.jmqx.cluster.netty.protocol.MetadataMessageType;
import com.jmqx.cluster.netty.protocol.MetadataWireCodec;
import com.jmqx.cluster.netty.protocol.MetadataWireMessage;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.LengthFieldBasedFrameDecoder;
import io.netty.handler.codec.LengthFieldPrepender;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * REPLICANT-side Netty metadata sync client.
 * Subscribes to CORE committed logs over a persistent connection, applies them in order, and reports ACKs.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public class NettyMetadataReplicantSyncClient implements MetadataReplicator {
    private static final Logger LOG = Logger.getLogger(NettyMetadataReplicantSyncClient.class.getName());

    private final String replicantNodeId;
    private final List<ClusterEndpoint> endpoints;
    private final int reconnectBackoffMs;
    private final int ackBatchSize;
    private final int ackFlushIntervalMs;
    private final MetadataLogApplier applier;
    private final Runnable resetAction;
    // Invoked right after resetAction on every RESET: the Core's snapshot may predate this node's own
    // subscriptions (e.g. after the Core restarted or cleaned this node's routes), so the node
    // re-announces the routes it still holds locally.
    private volatile Runnable afterResetAction;
    private final AtomicLong lastAppliedLogIndex = new AtomicLong(0L);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<ClusterEndpoint, EndpointHealth> endpointHealth = new HashMap<>();

    private Thread worker;
    private EventLoopGroup group;
    private volatile Channel channel;

    public NettyMetadataReplicantSyncClient(
        String replicantNodeId,
        Collection<String> endpoints,
        int reconnectBackoffMs,
        int ackBatchSize,
        int ackFlushIntervalMs,
        MetadataLogApplier applier,
        Runnable resetAction
    ) {
        this.replicantNodeId = replicantNodeId;
        this.endpoints = parseEndpoints(endpoints);
        this.reconnectBackoffMs = Math.max(300, reconnectBackoffMs);
        this.ackBatchSize = Math.max(1, ackBatchSize);
        this.ackFlushIntervalMs = Math.max(100, ackFlushIntervalMs);
        this.applier = applier;
        this.resetAction = resetAction;
        this.endpoints.forEach(endpoint -> endpointHealth.put(endpoint, new EndpointHealth()));
    }

    public void setAfterResetAction(Runnable afterResetAction) {
        this.afterResetAction = afterResetAction;
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        worker = new Thread(this::runLoop, "jmqx-cluster-replicant-netty-sync");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (worker != null) {
            worker.interrupt();
        }
        Channel current = channel;
        if (current != null) {
            current.close();
        }
        EventLoopGroup currentGroup = group;
        if (currentGroup != null) {
            currentGroup.shutdownGracefully(0, 5L, TimeUnit.SECONDS);
        }
    }

    private void runLoop() {
        while (running.get()) {
            boolean connected = false;
            for (ClusterEndpoint endpoint : selectEndpoints()) {
                if (!running.get()) {
                    return;
                }
                connected = connectAndConsume(endpoint);
                if (connected) {
                    endpointHealth.computeIfAbsent(endpoint, ignored -> new EndpointHealth()).onSuccess();
                    break;
                }
                endpointHealth.computeIfAbsent(endpoint, ignored -> new EndpointHealth()).onFailure(reconnectBackoffMs);
            }
            sleepQuietly(reconnectBackoffMs);
        }
    }

    private boolean connectAndConsume(ClusterEndpoint endpoint) {
        group = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        try {
            Bootstrap bootstrap = new Bootstrap();
            bootstrap.group(group)
                .channel(NioSocketChannel.class)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new LengthFieldBasedFrameDecoder(16 * 1024 * 1024, 0, 4, 0, 4));
                        ch.pipeline().addLast(MetadataWireCodec.decoder());
                        ch.pipeline().addLast(new LengthFieldPrepender(4));
                        ch.pipeline().addLast(MetadataWireCodec.encoder());
                        ch.pipeline().addLast(new ReplicantHandler(ackBatchSize, ackFlushIntervalMs));
                    }
                });
            channel = bootstrap.connect(endpoint.host(), endpoint.port()).syncUninterruptibly().channel();
            channel.writeAndFlush(new MetadataWireMessage(
                MetadataMessageType.SUBSCRIBE_REQUEST,
                0L,
                null,
                0L,
                lastAppliedLogIndex.get(),
                replicantNodeId,
                true,
                null,
                null
            )).syncUninterruptibly();
            channel.closeFuture().syncUninterruptibly();
            return running.get();
        } catch (Exception exception) {
            LOG.warning("[CLUSTER][REPLICANT][NETTY] sync failed endpoint=" + endpoint
                + ", error=" + exception.getMessage());
            return false;
        } finally {
            channel = null;
            if (group != null) {
                group.shutdownGracefully(0, 5L, TimeUnit.SECONDS).syncUninterruptibly();
                group = null;
            }
        }
    }

    private List<ClusterEndpoint> selectEndpoints() {
        List<ClusterEndpoint> active = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (ClusterEndpoint endpoint : endpoints) {
            EndpointHealth health = endpointHealth.get(endpoint);
            if (health == null || health.availableAtMillis <= now) {
                active.add(endpoint);
            }
        }
        if (!active.isEmpty()) {
            return active;
        }
        return new ArrayList<>(endpoints);
    }

    private final class ReplicantHandler extends SimpleChannelInboundHandler<MetadataWireMessage> {
        private final int ackBatchSize;
        private final int ackFlushIntervalMs;
        private int pendingAckCount;
        private long pendingAckIndex;
        private long lastAckNanos;

        private ReplicantHandler(int ackBatchSize, int ackFlushIntervalMs) {
            this.ackBatchSize = ackBatchSize;
            this.ackFlushIntervalMs = ackFlushIntervalMs;
            this.lastAckNanos = System.nanoTime();
        }

        @Override
        public void channelActive(ChannelHandlerContext ctx) {
            ctx.executor().scheduleAtFixedRate(
                () -> flushAckIfNeeded(ctx, true),
                ackFlushIntervalMs,
                ackFlushIntervalMs,
                TimeUnit.MILLISECONDS
            );
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, MetadataWireMessage message) {
            if (message.type() == MetadataMessageType.RESET) {
                // Every (re)connect starts with a RESET carrying a full snapshot of the Core's route
                // table, numbered up to the RESET's index; the stream continues from there.
                if (resetAction != null) {
                    resetAction.run();
                }
                Runnable afterReset = afterResetAction;
                if (afterReset != null) {
                    try {
                        afterReset.run();
                    } catch (Exception exception) {
                        LOG.warning("[CLUSTER][REPLICANT][NETTY] route re-announcement failed: " + exception.getMessage());
                    }
                }
                lastAppliedLogIndex.set(0L);
                pendingAckCount = 0;
                pendingAckIndex = 0L;
                return;
            }
            if (message.type() != MetadataMessageType.EVENT) {
                return;
            }
            MetadataCommand command = message.command();
            long logIndex = message.logIndex();
            if (applier != null) {
                applier.apply(logIndex, command);
            }
            long applied = lastAppliedLogIndex.updateAndGet(current -> Math.max(current, logIndex));
            pendingAckIndex = Math.max(pendingAckIndex, applied);
            pendingAckCount++;
            flushAckIfNeeded(ctx, false);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            ctx.close();
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            flushAckIfNeeded(ctx, true);
        }

        private void flushAckIfNeeded(ChannelHandlerContext ctx, boolean force) {
            if (!ctx.channel().isActive()) {
                return;
            }
            if (pendingAckCount <= 0) {
                return;
            }
            long now = System.nanoTime();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(now - lastAckNanos);
            if (!force && pendingAckCount < ackBatchSize && elapsedMs < ackFlushIntervalMs) {
                return;
            }
            ctx.writeAndFlush(new MetadataWireMessage(
                MetadataMessageType.ACK_REQUEST,
                0L,
                null,
                0L,
                pendingAckIndex,
                replicantNodeId,
                true,
                null,
                null
            ));
            pendingAckCount = 0;
            lastAckNanos = now;
        }
    }

    private static List<ClusterEndpoint> parseEndpoints(Collection<String> values) {
        List<ClusterEndpoint> result = new ArrayList<>();
        if (values == null) {
            return result;
        }
        for (String value : values) {
            ClusterEndpoint endpoint = ClusterEndpoint.parse(value);
            if (endpoint != null) {
                result.add(endpoint);
            }
        }
        return result;
    }

    private static void sleepQuietly(long millis) {
        try {
            TimeUnit.MILLISECONDS.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Availability state of a Core node.
     * Opens a brief circuit breaker after failures to avoid hammering unhealthy nodes.
     *
     * @author liucaiwen
     * @date 2026/4/9
     */
    private static final class EndpointHealth {
        private int failureCount;
        private long availableAtMillis;

        private void onSuccess() {
            failureCount = 0;
            availableAtMillis = 0L;
        }

        private void onFailure(int baseBackoffMs) {
            failureCount = Math.min(failureCount + 1, 10);
            int factor = 1 << Math.min(failureCount, 6);
            long delay = (long) baseBackoffMs * factor;
            availableAtMillis = System.currentTimeMillis() + Math.min(delay, 30_000L);
        }
    }
}
