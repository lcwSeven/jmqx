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

import com.jmqx.cluster.MetadataReplicator;
import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.LengthFieldBasedFrameDecoder;
import io.netty.handler.codec.LengthFieldPrepender;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.handler.flush.FlushConsolidationHandler;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Cross-node cluster PUBLISH message forwarding channel (zero-copy direct ByteBuf TLV codec + per-peer multi-connection striping + hot-reloadable dynamic node endpoints).
 * Selects a striped channel by hashing the topic to preserve per-topic FIFO ordering while fully utilizing multiple cores and sockets in parallel.
 */
public class NettyClusterMessageTransport implements MetadataReplicator {
    private static final Logger LOG = Logger.getLogger(NettyClusterMessageTransport.class.getName());
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5L;
    /** Frames held per stripe for a slow peer before the broker gives up on it. */
    private static final int MAX_PENDING_PER_STRIPE = 10_000;
    private static final io.netty.util.AttributeKey<PeerStripeKey> STRIPE_KEY =
        io.netty.util.AttributeKey.valueOf("jmqx.cluster.stripe");
    private static final java.util.concurrent.atomic.LongAdder FRAMES_DROPPED_SLOW_PEER =
        new java.util.concurrent.atomic.LongAdder();
    private static final short MAGIC = (short) 0x4A4D;
    private static final byte VERSION = 1;
    private static final short TAG_SOURCE_NODE_ID = 1;
    private static final short TAG_TOPIC = 2;
    private static final short TAG_PAYLOAD = 3;
    private static final short TAG_PUBLISH_QOS = 4;
    private static final short TAG_INCLUDE_NORMAL = 5;
    private static final short TAG_SHARED_GROUPS = 6;
    private static final int MAX_SEND_RETRIES = 2;
    private static final long SEND_RETRY_BACKOFF_MS = 150L;
    private static final int DEFAULT_STRIPES_PER_PEER = 4;
    private static final WriteBufferWaterMark WATER_MARK = new WriteBufferWaterMark(256 * 1024, 1024 * 1024);

    private final String localNodeId;
    private final String bindHost;
    private final int bindPort;
    private final int requestTimeoutMs;
    private final int stripesPerPeer;
    private final ConcurrentMap<String, ClusterEndpoint> nodeEndpointMap;
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile ClusterMessageConsumer messageConsumer = (topic, payload, publishQos, includeNormal, sharedGroups) -> {
    };
    private EventLoopGroup serverBossGroup;
    private EventLoopGroup serverWorkerGroup;
    private EventLoopGroup clientGroup;
    private Bootstrap clientBootstrap;
    private Channel serverChannel;
    private volatile int boundPort;

    private final ConcurrentMap<PeerStripeKey, Channel> outboundChannels = new ConcurrentHashMap<>();
    private final ConcurrentMap<PeerStripeKey, ChannelFuture> outboundConnectFutures = new ConcurrentHashMap<>();
    private final ConcurrentMap<PeerStripeKey, Deque<PendingSend>> pendingStripeSends = new ConcurrentHashMap<>();
    private final ConcurrentMap<PeerStripeKey, Object> stripeLocks = new ConcurrentHashMap<>();

    public NettyClusterMessageTransport(
        String localNodeId,
        String bindHost,
        int bindPort,
        int requestTimeoutMs,
        Map<String, String> nodeEndpoints
    ) {
        this(localNodeId, bindHost, bindPort, requestTimeoutMs, nodeEndpoints, DEFAULT_STRIPES_PER_PEER);
    }

    public NettyClusterMessageTransport(
        String localNodeId,
        String bindHost,
        int bindPort,
        int requestTimeoutMs,
        Map<String, String> nodeEndpoints,
        int stripesPerPeer
    ) {
        this.localNodeId = (localNodeId == null || localNodeId.isBlank()) ? "node-1" : localNodeId;
        this.bindHost = (bindHost == null || bindHost.isBlank()) ? "0.0.0.0" : bindHost;
        this.bindPort = bindPort < 0 ? 7900 : bindPort;
        this.requestTimeoutMs = Math.max(200, requestTimeoutMs);
        this.stripesPerPeer = Math.max(1, Math.min(8, stripesPerPeer));
        this.nodeEndpointMap = new ConcurrentHashMap<>(parseNodeEndpoints(nodeEndpoints));
    }

    public int boundPort() {
        return boundPort;
    }

    public int stripesPerPeer() {
        return stripesPerPeer;
    }

    public void updateNodeEndpoint(String nodeId, String rawEndpoint) {
        if (nodeId == null || nodeId.isBlank() || nodeId.equals(localNodeId)) {
            return;
        }
        ClusterEndpoint endpoint = ClusterEndpoint.parse(rawEndpoint);
        if (endpoint == null) {
            return;
        }
        ClusterEndpoint previous = nodeEndpointMap.put(nodeId.trim(), endpoint);
        if (previous != null && !previous.equals(endpoint)) {
            closeChannelsForEndpoint(previous);
        }
    }

    public void removeNodeEndpoint(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        ClusterEndpoint removed = nodeEndpointMap.remove(nodeId.trim());
        if (removed != null && !nodeEndpointMap.containsValue(removed)) {
            closeChannelsForEndpoint(removed);
        }
    }

    public void setMessageConsumer(ClusterMessageConsumer messageConsumer) {
        this.messageConsumer = messageConsumer == null ? (topic, payload, publishQos, includeNormal, sharedGroups) -> {
        } : messageConsumer;
    }

    public void dispatch(
        String topic,
        byte[] payload,
        int publishQos,
        String targetNodeId,
        boolean includeNormal,
        Set<String> sharedGroups
    ) {
        if (!running.get() || topic == null || topic.isBlank() || payload == null || targetNodeId == null || targetNodeId.isBlank()) {
            return;
        }
        if (targetNodeId.equals(localNodeId)) {
            return;
        }
        ClusterEndpoint endpoint = nodeEndpointMap.get(targetNodeId);
        if (endpoint == null) {
            LOG.fine(() -> "[CLUSTER][MSG] missing endpoint for nodeId=" + targetNodeId);
            return;
        }
        ClusterPublishFrame frame = new ClusterPublishFrame(
            localNodeId,
            topic,
            payload,
            normalizeQos(publishQos),
            includeNormal,
            normalizeSharedGroups(sharedGroups)
        );
        int stripe = Math.floorMod(topic.hashCode(), stripesPerPeer);
        sendOnce(new PeerStripeKey(endpoint, stripe), frame, 0);
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        serverBossGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        serverWorkerGroup = new MultiThreadIoEventLoopGroup(NioIoHandler.newFactory());
        clientGroup = new MultiThreadIoEventLoopGroup(Math.max(2, Math.min(8, stripesPerPeer)), NioIoHandler.newFactory());
        try {
            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(serverBossGroup, serverWorkerGroup)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK, WATER_MARK)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new LengthFieldBasedFrameDecoder(16 * 1024 * 1024, 0, 4, 0, 4));
                        ch.pipeline().addLast(new ClusterFrameDecoder());
                        ch.pipeline().addLast(new LengthFieldPrepender(4));
                        ch.pipeline().addLast(new ClusterFrameEncoder());
                        ch.pipeline().addLast(new ClusterServerHandler());
                    }
                });
            serverChannel = bootstrap.bind(bindHost, bindPort).syncUninterruptibly().channel();
            if (serverChannel.localAddress() instanceof InetSocketAddress inet) {
                boundPort = inet.getPort();
            }
            clientBootstrap = new Bootstrap()
                .group(clientGroup)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .option(ChannelOption.WRITE_BUFFER_WATER_MARK, WATER_MARK)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, requestTimeoutMs)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.SO_KEEPALIVE, true)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new FlushConsolidationHandler(256, true));
                        ch.pipeline().addLast(new LengthFieldPrepender(4));
                        ch.pipeline().addLast(new ClusterFrameEncoder());
                        // Frames held back while the peer's socket buffer was full resume here.
                        ch.pipeline().addLast(new ChannelInboundHandlerAdapter() {
                            @Override
                            public void channelWritabilityChanged(ChannelHandlerContext ctx) {
                                PeerStripeKey key = ctx.channel().attr(STRIPE_KEY).get();
                                if (key != null && ctx.channel().isWritable()) {
                                    drainPending(key, ctx.channel());
                                }
                                ctx.fireChannelWritabilityChanged();
                            }
                        });
                    }
                });
            LOG.info(() -> "[CLUSTER][MSG] server started nodeId=" + localNodeId
                + ", bind=" + bindHost + ":" + boundPort
                + ", stripesPerPeer=" + stripesPerPeer);
        } catch (Exception exception) {
            running.set(false);
            stop();
            throw new IllegalStateException("failed to start netty cluster message transport", exception);
        }
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (serverChannel != null) {
            serverChannel.close().syncUninterruptibly();
            serverChannel = null;
        }
        // No quiet period and all groups in parallel: shutdownGracefully() alone waits 2s per group.
        java.util.concurrent.Future<?> workerTermination = serverWorkerGroup == null ? null
            : serverWorkerGroup.shutdownGracefully(0, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        java.util.concurrent.Future<?> bossTermination = serverBossGroup == null ? null
            : serverBossGroup.shutdownGracefully(0, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        serverWorkerGroup = null;
        serverBossGroup = null;
        awaitTermination(workerTermination);
        awaitTermination(bossTermination);
        outboundConnectFutures.clear();
        pendingStripeSends.clear();
        outboundChannels.forEach((key, channel) -> {
            if (channel != null) {
                channel.close();
            }
        });
        outboundChannels.clear();
        if (clientGroup != null) {
            awaitTermination(clientGroup.shutdownGracefully(0, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            clientGroup = null;
        }
        clientBootstrap = null;
        LOG.info("[CLUSTER][MSG] server stopped");
    }

    private void closeChannelsForEndpoint(ClusterEndpoint endpoint) {
        outboundChannels.entrySet().removeIf(entry -> {
            if (entry.getKey().endpoint().equals(endpoint)) {
                Channel ch = entry.getValue();
                if (ch != null) {
                    ch.close();
                }
                return true;
            }
            return false;
        });
        outboundConnectFutures.entrySet().removeIf(entry -> entry.getKey().endpoint().equals(endpoint));
        pendingStripeSends.entrySet().removeIf(entry -> entry.getKey().endpoint().equals(endpoint));
    }

    private void sendOnce(PeerStripeKey key, ClusterPublishFrame frame, int attempt) {
        if (!running.get()) {
            return;
        }
        Object lock = stripeLocks.computeIfAbsent(key, ignored -> new Object());
        ChannelFuture connectFutureToAttach = null;
        synchronized (lock) {
            Channel cached = outboundChannels.get(key);
            Deque<PendingSend> pending = pendingStripeSends.get(key);
            if (cached != null && cached.isActive()) {
                if (pending == null || pending.isEmpty()) {
                    if (cached.isWritable()) {
                        writeToChannel(key, cached, frame, attempt);
                        return;
                    }
                    pending = new ArrayDeque<>();
                    pendingStripeSends.put(key, pending);
                }
                // The peer is not draining: queue behind the frames already waiting for this stripe and
                // resume when the buffer is writable again, instead of inflating it without bound.
                if (pending.size() >= MAX_PENDING_PER_STRIPE) {
                    FRAMES_DROPPED_SLOW_PEER.increment();
                    if (FRAMES_DROPPED_SLOW_PEER.sum() == 1L || FRAMES_DROPPED_SLOW_PEER.sum() % 1000L == 0L) {
                        LOG.warning("[CLUSTER][MSG] dropping frames for a peer that keeps not draining endpoint="
                            + key.endpoint() + ", stripe=" + key.stripe() + ", droppedSoFar=" + FRAMES_DROPPED_SLOW_PEER.sum());
                    }
                    return;
                }
                pending.addLast(new PendingSend(frame, attempt));
                // Writability may have returned before this frame was queued; no later event would flush it.
                drainPendingLocked(key, cached);
                return;
            }
            if (pending == null) {
                pending = new ArrayDeque<>();
                pendingStripeSends.put(key, pending);
            }
            pending.addLast(new PendingSend(frame, attempt));
            // Only a missing entry means "no connect in progress": the completion listener removes the
            // entry under this lock, so a done-but-not-yet-notified future must not trigger a second
            // connection for the same stripe (its frames would leave on two TCP streams).
            if (!outboundConnectFutures.containsKey(key)) {
                Bootstrap bootstrap = clientBootstrap;
                if (bootstrap == null || clientGroup == null || !running.get()) {
                    pendingStripeSends.remove(key);
                    return;
                }
                connectFutureToAttach = bootstrap.connect(key.endpoint().host(), key.endpoint().port());
                outboundConnectFutures.put(key, connectFutureToAttach);
            }
        }
        if (connectFutureToAttach == null) {
            return;
        }
        final ChannelFuture connectFuture = connectFutureToAttach;
        connectFuture.addListener((ChannelFutureListener) future -> {
            List<PendingSend> toSend;
            Channel channel = null;
            boolean succeeded = future.isSuccess();
            synchronized (lock) {
                outboundConnectFutures.remove(key, connectFuture);
                Deque<PendingSend> pending = pendingStripeSends.remove(key);
                toSend = pending == null ? List.of() : new ArrayList<>(pending);
                if (succeeded) {
                    channel = future.channel();
                    channel.attr(STRIPE_KEY).set(key);
                    outboundChannels.put(key, channel);
                    Channel connectedChannel = channel;
                    connectedChannel.closeFuture().addListener(closeFuture -> {
                        outboundChannels.remove(key, connectedChannel);
                        // Frames held back for this stripe must not stay queued forever after the peer went away.
                        Deque<PendingSend> leftover = pendingStripeSends.remove(key);
                        if (leftover != null) {
                            for (PendingSend item : leftover) {
                                scheduleRetry(key, item.frame(), item.attempt(), "channel-closed");
                            }
                        }
                    });
                    // Flush drained queue while holding lock so concurrent senders cannot overtake
                    for (PendingSend item : toSend) {
                        writeToChannel(key, connectedChannel, item.frame(), item.attempt());
                    }
                }
            }
            if (!succeeded) {
                for (PendingSend item : toSend) {
                    scheduleRetry(key, item.frame(), item.attempt(), "connect");
                }
            }
        });
    }

    private record PendingSend(ClusterPublishFrame frame, int attempt) {
    }

    /** Sends what was held back for the stripe while the peer's buffer was full. */
    private void drainPending(PeerStripeKey key, Channel channel) {
        Object lock = stripeLocks.computeIfAbsent(key, ignored -> new Object());
        synchronized (lock) {
            drainPendingLocked(key, channel);
        }
    }

    /** Must run under the stripe lock. */
    private void drainPendingLocked(PeerStripeKey key, Channel channel) {
        if (outboundChannels.get(key) != channel || !channel.isActive()) {
            return;
        }
        Deque<PendingSend> pending = pendingStripeSends.get(key);
        while (channel.isWritable() && pending != null && !pending.isEmpty()) {
            PendingSend next = pending.pollFirst();
            writeToChannel(key, channel, next.frame(), next.attempt());
        }
        if (pending != null && pending.isEmpty()) {
            pendingStripeSends.remove(key, pending);
        }
    }

    private static void awaitTermination(java.util.concurrent.Future<?> termination) {
        if (termination == null) {
            return;
        }
        try {
            termination.get(SHUTDOWN_TIMEOUT_SECONDS + 5L, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // Best effort: the JVM is shutting down anyway.
        }
    }

    /** Total frames dropped since start because a peer stayed above its high-water mark for too long. */
    public static long framesDroppedSlowPeerTotal() {
        return FRAMES_DROPPED_SLOW_PEER.sum();
    }

    private void writeToChannel(PeerStripeKey key, Channel channel, ClusterPublishFrame frame, int attempt) {
        if (channel == null || !channel.isActive()) {
            outboundChannels.remove(key, channel);
            scheduleRetry(key, frame, attempt, "inactive-channel");
            return;
        }
        channel.writeAndFlush(frame).addListener((ChannelFutureListener) writeFuture -> {
            if (writeFuture.isSuccess()) {
                return;
            }
            outboundChannels.remove(key, channel);
            channel.close();
            scheduleRetry(key, frame, attempt, "write");
        });
    }

    private void scheduleRetry(PeerStripeKey key, ClusterPublishFrame frame, int attempt, String reason) {
        if (!running.get()) {
            return;
        }
        if (attempt >= MAX_SEND_RETRIES) {
            LOG.warning(() -> "[CLUSTER][MSG] give up send after retries endpoint=" + key.endpoint()
                + ", stripe=" + key.stripe() + ", reason=" + reason + ", attempts=" + (attempt + 1));
            return;
        }
        EventLoopGroup group = clientGroup;
        if (group == null || group.isShuttingDown()) {
            return;
        }
        int nextAttempt = attempt + 1;
        long delayMs = SEND_RETRY_BACKOFF_MS * nextAttempt;
        group.next().schedule(
            () -> sendOnce(key, frame, nextAttempt),
            delayMs,
            TimeUnit.MILLISECONDS
        );
    }

    private static Map<String, ClusterEndpoint> parseNodeEndpoints(Map<String, String> nodeEndpoints) {
        if (nodeEndpoints == null || nodeEndpoints.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, ClusterEndpoint> result = new ConcurrentHashMap<>();
        nodeEndpoints.forEach((nodeId, rawEndpoint) -> {
            if (nodeId == null || nodeId.isBlank()) {
                return;
            }
            ClusterEndpoint endpoint = ClusterEndpoint.parse(rawEndpoint);
            if (endpoint != null) {
                result.put(nodeId.trim(), endpoint);
            }
        });
        return result;
    }

    private static int normalizeQos(int qos) {
        if (qos >= 2) {
            return 2;
        }
        return qos == 1 ? 1 : 0;
    }

    private static Set<String> normalizeSharedGroups(Set<String> sharedGroups) {
        if (sharedGroups == null) {
            return null;
        }
        List<String> sorted = new ArrayList<>();
        for (String group : sharedGroups) {
            if (group != null && !group.isBlank()) {
                sorted.add(group);
            }
        }
        Collections.sort(sorted);
        return new LinkedHashSet<>(sorted);
    }

    private static void writeTlvUtf8(ByteBuf out, short tag, String value) {
        out.writeShort(tag);
        int lengthIndex = out.writerIndex();
        out.writeInt(0);
        int start = out.writerIndex();
        ByteBufUtil.writeUtf8(out, value);
        out.setInt(lengthIndex, out.writerIndex() - start);
    }

    private static void writeTlvBytes(ByteBuf out, short tag, byte[] value) {
        byte[] safe = value == null ? new byte[0] : value;
        out.writeShort(tag);
        out.writeInt(safe.length);
        out.writeBytes(safe);
    }

    private static void writeTlvInt(ByteBuf out, short tag, int value) {
        out.writeShort(tag);
        out.writeInt(Integer.BYTES);
        out.writeInt(value);
    }

    private static void writeTlvBoolean(ByteBuf out, short tag, boolean value) {
        out.writeShort(tag);
        out.writeInt(1);
        out.writeByte(value ? 1 : 0);
    }

    private static void writeTlvSharedGroups(ByteBuf out, short tag, Set<String> groups) {
        out.writeShort(tag);
        int lengthIndex = out.writerIndex();
        out.writeInt(0);
        int start = out.writerIndex();
        out.writeShort(groups.size());
        for (String group : groups) {
            int gLenIndex = out.writerIndex();
            out.writeShort(0);
            int gStart = out.writerIndex();
            ByteBufUtil.writeUtf8(out, group);
            out.setShort(gLenIndex, out.writerIndex() - gStart);
        }
        out.setInt(lengthIndex, out.writerIndex() - start);
    }

    private static final class ClusterFrameEncoder extends MessageToByteEncoder<ClusterPublishFrame> {
        @Override
        protected void encode(ChannelHandlerContext ctx, ClusterPublishFrame frame, ByteBuf out) {
            out.writeShort(MAGIC);
            out.writeByte(VERSION);
            boolean hasSource = frame.sourceNodeId() != null && !frame.sourceNodeId().isBlank();
            boolean hasGroups = frame.sharedGroups() != null;
            int fieldCount = 4 + (hasSource ? 1 : 0) + (hasGroups ? 1 : 0);
            out.writeShort(fieldCount);
            if (hasSource) {
                writeTlvUtf8(out, TAG_SOURCE_NODE_ID, frame.sourceNodeId());
            }
            writeTlvUtf8(out, TAG_TOPIC, frame.topic());
            writeTlvBytes(out, TAG_PAYLOAD, frame.payload());
            writeTlvInt(out, TAG_PUBLISH_QOS, normalizeQos(frame.publishQos()));
            writeTlvBoolean(out, TAG_INCLUDE_NORMAL, frame.includeNormal());
            if (hasGroups) {
                writeTlvSharedGroups(out, TAG_SHARED_GROUPS, frame.sharedGroups());
            }
        }
    }

    private static final class ClusterFrameDecoder extends ByteToMessageDecoder {
        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
            if (in.readableBytes() < 5) {
                return;
            }
            short magic = in.readShort();
            if (magic != MAGIC) {
                throw new IllegalStateException("invalid cluster publish frame magic");
            }
            byte version = in.readByte();
            if (version != VERSION) {
                throw new IllegalStateException("unsupported cluster publish frame version: " + version);
            }
            int fieldCount = in.readUnsignedShort();
            String sourceNodeId = null;
            String topic = null;
            byte[] body = null;
            int publishQos = 0;
            boolean includeNormal = true;
            Set<String> sharedGroups = null;
            for (int i = 0; i < fieldCount; i++) {
                int tag = in.readUnsignedShort();
                int length = in.readInt();
                if (length < 0 || length > in.readableBytes()) {
                    throw new IllegalStateException("invalid field length: " + length);
                }
                int fieldEnd = in.readerIndex() + length;
                switch (tag) {
                    case TAG_SOURCE_NODE_ID -> sourceNodeId = length == 0 ? null : in.toString(in.readerIndex(), length, StandardCharsets.UTF_8);
                    case TAG_TOPIC -> topic = length == 0 ? null : in.toString(in.readerIndex(), length, StandardCharsets.UTF_8);
                    case TAG_PAYLOAD -> {
                        body = new byte[length];
                        in.getBytes(in.readerIndex(), body);
                    }
                    case TAG_PUBLISH_QOS -> {
                        if (length == Integer.BYTES) {
                            publishQos = in.getInt(in.readerIndex());
                        }
                    }
                    case TAG_INCLUDE_NORMAL -> {
                        if (length > 0) {
                            includeNormal = in.getByte(in.readerIndex()) != 0;
                        }
                    }
                    case TAG_SHARED_GROUPS -> {
                        if (length >= 2) {
                            int pos = in.readerIndex();
                            int count = in.getUnsignedShort(pos);
                            pos += 2;
                            sharedGroups = new LinkedHashSet<>(count);
                            for (int g = 0; g < count && pos + 2 <= fieldEnd; g++) {
                                int gLen = in.getUnsignedShort(pos);
                                pos += 2;
                                if (pos + gLen > fieldEnd) {
                                    break;
                                }
                                String group = in.toString(pos, gLen, StandardCharsets.UTF_8);
                                pos += gLen;
                                if (!group.isBlank()) {
                                    sharedGroups.add(group);
                                }
                            }
                        } else {
                            sharedGroups = Collections.emptySet();
                        }
                    }
                    default -> {
                        // Ignore unknown tags for forward compatibility
                    }
                }
                in.readerIndex(fieldEnd);
            }
            if (topic == null || topic.isBlank() || body == null) {
                throw new IllegalStateException("missing required field(topic/payload)");
            }
            out.add(new ClusterPublishFrame(sourceNodeId, topic, body, normalizeQos(publishQos), includeNormal, sharedGroups));
        }
    }

    private final class ClusterServerHandler extends SimpleChannelInboundHandler<ClusterPublishFrame> {
        @Override
        protected void channelRead0(ChannelHandlerContext ctx, ClusterPublishFrame msg) {
            if (msg == null || msg.topic() == null || msg.topic().isBlank() || msg.payload() == null) {
                return;
            }
            messageConsumer.accept(msg.topic(), msg.payload(), msg.publishQos(), msg.includeNormal(), msg.sharedGroups());
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            ctx.close();
        }
    }

    @FunctionalInterface
    public interface ClusterMessageConsumer {
        void accept(String topic, byte[] payload, int publishQos, boolean includeNormal, Set<String> sharedGroups);
    }

    private record PeerStripeKey(ClusterEndpoint endpoint, int stripe) {
    }

    private record ClusterPublishFrame(
        String sourceNodeId,
        String topic,
        byte[] payload,
        int publishQos,
        boolean includeNormal,
        Set<String> sharedGroups
    ) {
    }
}
