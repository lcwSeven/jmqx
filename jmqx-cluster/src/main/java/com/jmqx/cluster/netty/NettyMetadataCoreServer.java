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
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.cluster.MetadataLogApplier;
import com.jmqx.cluster.MetadataReplicator;
import com.jmqx.cluster.core.MetadataSnapshot;
import com.jmqx.cluster.core.SofaJraftMetadataCommandGateway;
import com.jmqx.cluster.netty.protocol.MetadataMessageType;
import com.jmqx.cluster.netty.protocol.MetadataWireCodec;
import com.jmqx.cluster.netty.protocol.MetadataWireMessage;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.LengthFieldBasedFrameDecoder;
import io.netty.handler.codec.LengthFieldPrepender;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * CORE-side metadata Netty server.
 * Provides command submission, event stream subscription, ACK watermark reporting, replay, and snapshot reset capabilities.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public class NettyMetadataCoreServer implements MetadataReplicator, MetadataLogApplier {
    private static final Logger LOG = Logger.getLogger(NettyMetadataCoreServer.class.getName());
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5L;

    private final String bindHost;
    private final int bindPort;
    private final MetadataCommandGateway gateway;
    private final Supplier<MetadataSnapshot> snapshotSupplier;
    private final int maxReplayEvents;
    /**
     * Maximum window of un-ACKed events allowed per replicant.
     * Pauses pushing when the window is full until ACKs replenish capacity.
     */
    private final int replicantMaxInFlightEvents;
    /**
     * Maximum batch size per push trigger to avoid holding a single loop iteration too long.
     */
    private final int replicantPushBatchSize;
    private final long nodeDownCleanupDelayMs;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ConcurrentSkipListMap<Long, MetadataCommand> eventHistory = new ConcurrentSkipListMap<>();
    private final AtomicLong lastAppliedLogIndex = new AtomicLong(0L);
    private final Map<String, ReplicantSession> replicantSessions = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ScheduledFuture<?>> pendingNodeCleanupTasks = new ConcurrentHashMap<>();
    private volatile Predicate<String> nodeAlive;
    private final ScheduledExecutorService cleanupExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "jmqx-node-cleanup");
        thread.setDaemon(true);
        return thread;
    });

    private final ExecutorService submitExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private Channel serverChannel;
    private volatile int boundPort;

    public NettyMetadataCoreServer(
        String bindHost,
        int bindPort,
        MetadataCommandGateway gateway,
        Supplier<MetadataSnapshot> snapshotSupplier,
        int maxReplayEvents,
        int replicantMaxInFlightEvents,
        int replicantPushBatchSize,
        int nodeDownCleanupDelayMs
    ) {
        this.bindHost = (bindHost == null || bindHost.isBlank()) ? "0.0.0.0" : bindHost;
        this.bindPort = bindPort < 0 ? 7800 : bindPort;
        this.gateway = gateway;
        this.snapshotSupplier = snapshotSupplier == null ? () -> new MetadataSnapshot(0L, List.of()) : snapshotSupplier;
        this.maxReplayEvents = Math.max(1000, maxReplayEvents);
        this.replicantMaxInFlightEvents = Math.max(128, replicantMaxInFlightEvents);
        this.replicantPushBatchSize = Math.max(16, replicantPushBatchSize);
        this.nodeDownCleanupDelayMs = Math.max(1000L, nodeDownCleanupDelayMs);
    }

    /**
     * Lets the node cleanup re-check liveness right before every route it unregisters, so a node that
     * came back (membership lease renewed) is not partially cleaned up.
     */
    public void setNodeAlivePredicate(Predicate<String> nodeAlive) {
        this.nodeAlive = nodeAlive;
    }

    /**
     * Schedules the removal of a node's subscription routes. Callers drive this from membership lease
     * expiry, not from the state of the sync connection: a Replicant whose sync channel dropped but
     * which is still alive keeps its clients and must keep its routes.
     */
    public void onNodeDown(String nodeId) {
        scheduleNodeCleanup(nodeId);
    }

    public int boundPort() {
        return boundPort;
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        bossGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        workerGroup = new MultiThreadIoEventLoopGroup(NioIoHandler.newFactory());
        try {
            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new LengthFieldBasedFrameDecoder(16 * 1024 * 1024, 0, 4, 0, 4));
                        ch.pipeline().addLast(MetadataWireCodec.decoder());
                        ch.pipeline().addLast(new LengthFieldPrepender(4));
                        ch.pipeline().addLast(MetadataWireCodec.encoder());
                        ch.pipeline().addLast(new CoreHandler());
                    }
                });
            serverChannel = bootstrap.bind(bindHost, bindPort).syncUninterruptibly().channel();
            if (serverChannel.localAddress() instanceof InetSocketAddress inet) {
                boundPort = inet.getPort();
            }
            LOG.info(() -> "[CLUSTER][CORE][NETTY] metadata server started at " + bindHost + ":" + boundPort);
        } catch (Exception exception) {
            running.set(false);
            stop();
            throw new IllegalStateException("failed to start netty metadata core server", exception);
        }
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        replicantSessions.values().forEach(session -> session.ctx().close());
        replicantSessions.clear();
        pendingNodeCleanupTasks.values().forEach(task -> task.cancel(false));
        pendingNodeCleanupTasks.clear();
        cleanupExecutor.shutdownNow();
        submitExecutor.shutdownNow();
        if (serverChannel != null) {
            serverChannel.close().syncUninterruptibly();
            serverChannel = null;
        }
        java.util.concurrent.Future<?> workerTermination = workerGroup == null ? null
            : workerGroup.shutdownGracefully(0, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        java.util.concurrent.Future<?> bossTermination = bossGroup == null ? null
            : bossGroup.shutdownGracefully(0, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        workerGroup = null;
        bossGroup = null;
        awaitTermination(workerTermination);
        awaitTermination(bossTermination);
        LOG.info("[CLUSTER][CORE][NETTY] metadata server stopped");
    }

    @Override
    public void apply(long logIndex, MetadataCommand command) {
        if (!running.get() || command == null) {
            return;
        }
        lastAppliedLogIndex.updateAndGet(current -> Math.max(current, logIndex));
        eventHistory.put(logIndex, command);
        trimHistoryIfNeeded();
        replicantSessions.forEach(this::trySendAvailable);
    }

    private void onSubmit(ChannelHandlerContext ctx, MetadataWireMessage request) {
        submitExecutor.execute(() -> {
            MetadataCommand command = request.command();
            long logIndex = gateway.submit(command);
            sendSubmitResponse(ctx, request.requestId(), logIndex, command);
        });
    }

    private void onSubmitBatch(ChannelHandlerContext ctx, MetadataWireMessage request) {
        submitExecutor.execute(() -> {
            List<MetadataCommand> commands = request.commands();
            long logIndex = gateway.submitBatch(commands);
            MetadataCommand sample = (commands == null || commands.isEmpty()) ? null : commands.get(0);
            sendSubmitResponse(ctx, request.requestId(), logIndex, sample);
        });
    }

    private void sendSubmitResponse(ChannelHandlerContext ctx, long requestId, long logIndex, MetadataCommand sampleCommand) {
        if (!ctx.channel().isActive()) {
            return;
        }
        boolean success = logIndex >= 0L;
        String leaderEndpoint = null;
        String errorMessage = null;
        if (!success) {
            leaderEndpoint = gateway.leaderEndpoint(sampleCommand);
            if (leaderEndpoint == null && gateway instanceof SofaJraftMetadataCommandGateway raftGateway) {
                leaderEndpoint = raftGateway.leaderEndpoint();
            }
            errorMessage = leaderEndpoint != null ? "not leader" : "submit failed";
        }
        ctx.writeAndFlush(new MetadataWireMessage(
            MetadataMessageType.SUBMIT_RESPONSE,
            requestId,
            null,
            logIndex,
            0L,
            null,
            success,
            leaderEndpoint,
            errorMessage
        ));
    }

    /**
     * Every (re)connect rebuilds the replicant from a full snapshot before streaming continues. The
     * sequence numbers of the stream are a per-process counter: they restart with the raft log replay and
     * differ between Cores, so a position reported by the peer says nothing about this process. Resuming
     * from such a position used to starve replicants forever after a Core restart (the requested index
     * was far beyond everything the restarted process would ever produce again).
     */
    private void onSubscribe(ChannelHandlerContext ctx, MetadataWireMessage request) {
        String replicantNodeId = request.nodeId();
        if (replicantNodeId == null || replicantNodeId.isBlank()) {
            ctx.close();
            return;
        }
        MetadataSnapshot snapshot = snapshotSupplier.get();
        long snapshotBase = Math.max(snapshot.baseLogIndex(), 0L);
        ReplicantSession newSession = new ReplicantSession(replicantNodeId, ctx, snapshotBase, snapshotBase);
        // The reset and the snapshot go on the wire before the session becomes visible to pushers;
        // otherwise an event applied concurrently could be delivered ahead of the RESET and be wiped
        // by the replicant's own reset.
        writeSnapshot(ctx, snapshot, snapshotBase);
        ReplicantSession oldSession = replicantSessions.put(replicantNodeId, newSession);
        cancelNodeCleanup(replicantNodeId);
        if (oldSession != null && oldSession.ctx() != ctx) {
            oldSession.ctx().close();
        }
        trySendAvailable(replicantNodeId, newSession);
    }

    private void writeSnapshot(ChannelHandlerContext ctx, MetadataSnapshot snapshot, long snapshotBase) {
        ctx.write(new MetadataWireMessage(
            MetadataMessageType.RESET,
            0L,
            null,
            snapshotBase,
            0L,
            null,
            true,
            null,
            null
        ));
        // Snapshot entries are numbered so that the last one lands exactly on the snapshot base;
        // the stream then continues at base + 1. The base is never smaller than the number of entries
        // in practice (every entry is itself an applied event), but clamp anyway so that indexes stay
        // positive: the replicant drops events with an index <= its applied index, and 0 would be one.
        int commandCount = snapshot.commands().size();
        long current = commandCount == 0 ? snapshotBase : Math.max(1L, snapshotBase - commandCount + 1L);
        for (MetadataCommand command : snapshot.commands()) {
            ctx.write(new MetadataWireMessage(
                MetadataMessageType.EVENT,
                0L,
                command,
                current,
                0L,
                null,
                true,
                null,
                null
            ));
            current++;
        }
        ctx.flush();
    }

    private void scheduleNodeCleanup(String nodeId) {
        if (!running.get() || nodeId == null || nodeId.isBlank()) {
            return;
        }
        cancelNodeCleanup(nodeId);
        ScheduledFuture<?> task = cleanupExecutor.schedule(
            () -> executeNodeCleanup(nodeId),
            nodeDownCleanupDelayMs,
            TimeUnit.MILLISECONDS
        );
        pendingNodeCleanupTasks.put(nodeId, task);
    }

    private void cancelNodeCleanup(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        ScheduledFuture<?> task = pendingNodeCleanupTasks.remove(nodeId);
        if (task != null) {
            task.cancel(false);
        }
    }

    private void executeNodeCleanup(String nodeId) {
        if (!running.get() || nodeId == null || nodeId.isBlank()) {
            pendingNodeCleanupTasks.remove(nodeId);
            return;
        }
        if (replicantSessions.containsKey(nodeId)) {
            pendingNodeCleanupTasks.remove(nodeId);
            return;
        }
        MetadataSnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.commands() == null || snapshot.commands().isEmpty()) {
            pendingNodeCleanupTasks.remove(nodeId);
            return;
        }
        int failed = 0;
        for (MetadataCommand command : snapshot.commands()) {
            if (command == null || !"route.subscription".equals(command.namespace())) {
                continue;
            }
            if (!"register".equals(command.operation())) {
                continue;
            }
            if (!nodeId.equals(command.sourceNodeId())) {
                continue;
            }
            if (command.key() == null || command.key().isBlank()) {
                continue;
            }
            // The node may have come back while this cleanup was running or waiting.
            Predicate<String> alive = nodeAlive;
            if ((alive != null && alive.test(nodeId)) || replicantSessions.containsKey(nodeId)) {
                pendingNodeCleanupTasks.remove(nodeId);
                return;
            }
            long committed = gateway.submit(new MetadataCommand(
                "route.subscription",
                "unregister",
                command.key(),
                command.value(),
                nodeId
            ));
            if (committed < 0) {
                failed++;
            }
        }
        if (failed > 0 && running.get() && !replicantSessions.containsKey(nodeId)) {
            scheduleNodeCleanup(nodeId);
            return;
        }
        pendingNodeCleanupTasks.remove(nodeId);
    }

    private void onAck(ChannelHandlerContext ctx, MetadataWireMessage request) {
        String replicantNodeId = request.nodeId();
        long ack = request.lastAppliedLogIndex();
        if (replicantNodeId != null && !replicantNodeId.isBlank()) {
            ReplicantSession session = replicantSessions.get(replicantNodeId);
            if (session != null) {
                session.ackedLogIndex().updateAndGet(current -> Math.max(current, ack));
                trySendAvailable(replicantNodeId, session);
            }
        }
        ctx.writeAndFlush(new MetadataWireMessage(
            MetadataMessageType.ACK_RESPONSE,
            request.requestId(),
            null,
            0L,
            0L,
            null,
            true,
            null,
            null
        ));
    }

    /**
     * Advances incremental event delivery to the replicant using a sliding window.
     * The window is bounded by two parameters:
     * 1. Maximum un-ACKed events (in-flight)
     * 2. Maximum batch size per push
     */
    private void trySendAvailable(String nodeId, ReplicantSession session) {
        if (session == null) {
            return;
        }
        ChannelHandlerContext ctx = session.ctx();
        while (true) {
            if (!ctx.channel().isActive()) {
                replicantSessions.remove(nodeId, session);
                return;
            }
            if (!session.pushing().compareAndSet(false, true)) {
                return;
            }
            int sentCount = 0;
            try {
                long acked = session.ackedLogIndex().get();
                long sent = session.sentLogIndex().get();
                long inFlight = Math.max(0L, sent - acked);
                long remainingWindow = replicantMaxInFlightEvents - inFlight;
                if (remainingWindow <= 0) {
                    return;
                }
                int budget = (int) Math.min((long) replicantPushBatchSize, remainingWindow);
                if (budget <= 0) {
                    return;
                }
                long nextIndex = sent + 1L;
                long lastSentIndex = sent;
                for (Map.Entry<Long, MetadataCommand> entry : eventHistory.tailMap(nextIndex, true).entrySet()) {
                    if (sentCount >= budget) {
                        break;
                    }
                    ctx.write(new MetadataWireMessage(
                        MetadataMessageType.EVENT,
                        0L,
                        entry.getValue(),
                        entry.getKey(),
                        0L,
                        null,
                        true,
                        null,
                        null
                    ));
                    lastSentIndex = entry.getKey();
                    sentCount++;
                }
                if (sentCount > 0) {
                    final long flushUntil = lastSentIndex;
                    session.sentLogIndex().updateAndGet(previous -> Math.max(previous, flushUntil));
                    ctx.flush();
                }
            } finally {
                session.pushing().set(false);
            }
            // Re-check after releasing pushing to prevent lost wakeups from concurrent apply/ack calls.
            long ackedAfter = session.ackedLogIndex().get();
            long sentAfter = session.sentLogIndex().get();
            long latest = lastAppliedLogIndex.get();
            if (!ctx.channel().isActive() || sentAfter >= latest || (sentAfter - ackedAfter) >= replicantMaxInFlightEvents) {
                return;
            }
            if (sentCount == 0 && !eventHistory.tailMap(sentAfter + 1L, true).isEmpty()) {
                continue;
            }
            if (sentCount == 0) {
                return;
            }
        }
    }

    private void trimHistoryIfNeeded() {
        while (eventHistory.size() > maxReplayEvents) {
            Map.Entry<Long, MetadataCommand> entry = eventHistory.pollFirstEntry();
            if (entry == null) {
                break;
            }
        }
    }

    private final class CoreHandler extends SimpleChannelInboundHandler<MetadataWireMessage> {
        @Override
        protected void channelRead0(ChannelHandlerContext ctx, MetadataWireMessage message) {
            if (message == null) {
                return;
            }
            if (message.type() == MetadataMessageType.SUBMIT_REQUEST) {
                onSubmit(ctx, message);
                return;
            }
            if (message.type() == MetadataMessageType.SUBMIT_BATCH_REQUEST) {
                onSubmitBatch(ctx, message);
                return;
            }
            if (message.type() == MetadataMessageType.SUBSCRIBE_REQUEST) {
                onSubscribe(ctx, message);
                return;
            }
            if (message.type() == MetadataMessageType.ACK_REQUEST) {
                onAck(ctx, message);
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            // Only forget the session. Route cleanup is driven by membership lease expiry
            // (see onNodeDown): a dropped sync connection alone says nothing about the node.
            replicantSessions.entrySet().removeIf(entry -> Objects.equals(entry.getValue().ctx(), ctx));
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            ctx.close();
        }
    }

    /**
     * Replicant session state.
     * ackedLogIndex tracks the log position acknowledged by the peer, and sentLogIndex tracks the position already sent by CORE.
     *
     * @author liucaiwen
     * @date 2026/4/9
     */
    private record ReplicantSession(
        String nodeId,
        ChannelHandlerContext ctx,
        AtomicLong ackedLogIndex,
        AtomicLong sentLogIndex,
        AtomicBoolean pushing
    ) {
        private ReplicantSession(String nodeId, ChannelHandlerContext ctx, long ackedLogIndex, long sentLogIndex) {
            this(
                nodeId,
                ctx,
                new AtomicLong(ackedLogIndex),
                new AtomicLong(sentLogIndex),
                new AtomicBoolean(false)
            );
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
}
