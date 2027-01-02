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
import com.jmqx.cluster.consensus.ConsensusShardDomain;
import com.jmqx.cluster.consensus.ConsensusShardRouter;
import com.jmqx.cluster.netty.protocol.MetadataMessageType;
import com.jmqx.cluster.netty.protocol.MetadataWireCodec;
import com.jmqx.cluster.netty.protocol.MetadataWireMessage;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Full-duplex multiplexed Netty metadata write gateway.
 * Replaces the legacy synchronized + single CountDownLatch serial wait with support for thousands of concurrent in-flight requests per connection,
 * batch submission (SUBMIT_BATCH_REQUEST), per-domain Leader hint caching, automatic redirection, and dynamic node list refresh.
 */
public class NettyMetadataCommandGateway implements MetadataCommandGateway {
    private static final Logger LOG = Logger.getLogger(NettyMetadataCommandGateway.class.getName());
    private static final long DEFAULT_PREFERRED_LEADER_TTL_MS = 15_000L;
    private static final int DEFAULT_PREFERRED_LEADER_MAX_FAILURES = 3;
    private static final int MAX_IN_FLIGHT_PER_ENDPOINT = 4096;

    private volatile List<ClusterEndpoint> endpoints;
    private final int requestTimeoutMs;
    private final long preferredLeaderTtlMs;
    private final int preferredLeaderMaxFailures;
    private final EventLoopGroup ioGroup;
    private final ConcurrentMap<ClusterEndpoint, EndpointClient> endpointClients = new ConcurrentHashMap<>();
    private final AtomicLong requestId = new AtomicLong(1L);
    private final ConcurrentMap<String, LeaderHint> leaderHintsByDomain = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public NettyMetadataCommandGateway(Collection<String> endpoints, int requestTimeoutMs) {
        this(endpoints, requestTimeoutMs, DEFAULT_PREFERRED_LEADER_TTL_MS, DEFAULT_PREFERRED_LEADER_MAX_FAILURES);
    }

    public NettyMetadataCommandGateway(
        Collection<String> endpoints,
        int requestTimeoutMs,
        long preferredLeaderTtlMs,
        int preferredLeaderMaxFailures
    ) {
        this.endpoints = List.copyOf(parseEndpoints(endpoints));
        this.requestTimeoutMs = Math.max(300, requestTimeoutMs);
        this.preferredLeaderTtlMs = Math.max(1000L, preferredLeaderTtlMs);
        this.preferredLeaderMaxFailures = Math.max(1, preferredLeaderMaxFailures);
        this.ioGroup = new MultiThreadIoEventLoopGroup(2, NioIoHandler.newFactory());
    }

    public void updateCoreEndpoints(Collection<String> newEndpoints) {
        List<ClusterEndpoint> parsed = parseEndpoints(newEndpoints);
        if (!parsed.isEmpty()) {
            this.endpoints = List.copyOf(parsed);
        }
    }

    @Override
    public long submit(MetadataCommand command) {
        if (command == null || closed.get()) {
            return -1L;
        }
        String domainKey = ConsensusShardRouter.domainFor(command).name();
        return executeWithRedirect(
            domainKey,
            id -> new MetadataWireMessage(MetadataMessageType.SUBMIT_REQUEST, id, command, 0L, 0L, null, true, null, null)
        );
    }

    @Override
    public long submitBatch(List<MetadataCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            return 0L;
        }
        if (closed.get()) {
            return -1L;
        }
        if (commands.size() == 1) {
            return submit(commands.get(0));
        }
        String domainKey = ConsensusShardRouter.domainFor(commands.get(0)).name();
        return executeWithRedirect(
            domainKey,
            id -> MetadataWireMessage.submitBatchRequest(id, commands)
        );
    }

    @Override
    public CompletableFuture<Long> submitAsync(MetadataCommand command) {
        if (command == null || closed.get()) {
            return CompletableFuture.completedFuture(-1L);
        }
        String domainKey = ConsensusShardRouter.domainFor(command).name();
        List<ClusterEndpoint> candidates = buildCandidates(getPreferredLeaderIfValid(domainKey));
        if (candidates.isEmpty()) {
            return CompletableFuture.completedFuture(-1L);
        }
        ClusterEndpoint first = candidates.get(0);
        EndpointClient client = endpointClients.computeIfAbsent(first, EndpointClient::new);
        long reqId = requestId.getAndIncrement();
        MetadataWireMessage message = new MetadataWireMessage(
            MetadataMessageType.SUBMIT_REQUEST, reqId, command, 0L, 0L, null, true, null, null
        );
        return client.sendAsync(reqId, message, requestTimeoutMs).thenApply(response -> {
            if (response != null && response.success()) {
                markPreferredLeader(domainKey, first.host() + ":" + first.port());
                return response.logIndex();
            }
            if (response != null && response.leaderEndpoint() != null && !response.leaderEndpoint().isBlank()) {
                markPreferredLeader(domainKey, response.leaderEndpoint());
            } else {
                markFailureIfPreferred(domainKey, first);
            }
            return -1L;
        });
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        endpointClients.values().forEach(EndpointClient::close);
        endpointClients.clear();
        // No quiet period: the default one keeps the event loop threads (and so a non-exiting JVM) alive 2s longer.
        ioGroup.shutdownGracefully(0L, 5L, java.util.concurrent.TimeUnit.SECONDS);
    }

    private long executeWithRedirect(String domainKey, java.util.function.LongFunction<MetadataWireMessage> messageFactory) {
        List<ClusterEndpoint> candidates = buildCandidates(getPreferredLeaderIfValid(domainKey));
        for (ClusterEndpoint endpoint : candidates) {
            if (endpoint == null) {
                continue;
            }
            SubmitResponse response = submitToEndpoint(endpoint, messageFactory);
            if (response == null) {
                markFailureIfPreferred(domainKey, endpoint);
                continue;
            }
            if (response.success()) {
                markPreferredLeader(domainKey, endpoint.host() + ":" + endpoint.port());
                return response.logIndex();
            }
            if (response.leaderEndpoint() != null && !response.leaderEndpoint().isBlank()) {
                String leaderHint = response.leaderEndpoint();
                markPreferredLeader(domainKey, leaderHint);
                ClusterEndpoint leaderEndpoint = ClusterEndpoint.parse(leaderHint);
                if (leaderEndpoint != null && !endpoint.equals(leaderEndpoint)) {
                    SubmitResponse redirected = submitToEndpoint(leaderEndpoint, messageFactory);
                    if (redirected != null && redirected.success()) {
                        markPreferredLeader(domainKey, leaderHint);
                        return redirected.logIndex();
                    }
                    markFailureIfPreferred(domainKey, leaderEndpoint);
                }
                continue;
            }
            markFailureIfPreferred(domainKey, endpoint);
        }
        return -1L;
    }

    private List<ClusterEndpoint> buildCandidates(String preferredLeaderEndpoint) {
        List<ClusterEndpoint> currentEndpoints = this.endpoints;
        List<ClusterEndpoint> result = new ArrayList<>(currentEndpoints.size() + 1);
        ClusterEndpoint preferred = ClusterEndpoint.parse(preferredLeaderEndpoint);
        if (preferred != null) {
            result.add(preferred);
        }
        for (ClusterEndpoint endpoint : currentEndpoints) {
            if (!endpoint.equals(preferred)) {
                result.add(endpoint);
            }
        }
        return result;
    }

    private SubmitResponse submitToEndpoint(
        ClusterEndpoint endpoint,
        java.util.function.LongFunction<MetadataWireMessage> messageFactory
    ) {
        try {
            EndpointClient client = endpointClients.computeIfAbsent(endpoint, EndpointClient::new);
            long currentRequestId = requestId.getAndIncrement();
            return client.sendAsync(currentRequestId, messageFactory.apply(currentRequestId), requestTimeoutMs)
                .get(requestTimeoutMs + 200L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception exception) {
            LOG.warning("[CLUSTER][REPLICANT][NETTY] submit failed endpoint=" + endpoint
                + ", error=" + exception.getMessage());
            return null;
        }
    }

    private String getPreferredLeaderIfValid(String domainKey) {
        LeaderHint hint = leaderHintsByDomain.get(domainKey);
        if (hint == null) {
            hint = leaderHintsByDomain.get(ConsensusShardDomain.CONTROL.name());
        }
        if (hint == null || hint.endpoint == null || hint.endpoint.isBlank()) {
            return null;
        }
        if (System.currentTimeMillis() - hint.updatedAtMs > preferredLeaderTtlMs) {
            leaderHintsByDomain.remove(domainKey, hint);
            return null;
        }
        return hint.endpoint;
    }

    private void markPreferredLeader(String domainKey, String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return;
        }
        leaderHintsByDomain.put(domainKey, new LeaderHint(endpoint, System.currentTimeMillis(), 0));
    }

    private void markFailureIfPreferred(String domainKey, ClusterEndpoint endpoint) {
        if (endpoint == null) {
            return;
        }
        String endpointStr = endpoint.host() + ":" + endpoint.port();
        leaderHintsByDomain.computeIfPresent(domainKey, (ignored, hint) -> {
            if (!endpointStr.equals(hint.endpoint)) {
                return hint;
            }
            int failures = hint.failures + 1;
            return failures >= preferredLeaderMaxFailures ? null : new LeaderHint(hint.endpoint, hint.updatedAtMs, failures);
        });
    }

    private static List<ClusterEndpoint> parseEndpoints(Collection<String> values) {
        List<ClusterEndpoint> result = new ArrayList<>();
        if (values == null) {
            return result;
        }
        for (String value : values) {
            ClusterEndpoint endpoint = ClusterEndpoint.parse(value);
            if (endpoint != null && !result.contains(endpoint)) {
                result.add(endpoint);
            }
        }
        return result;
    }

    private final class EndpointClient {
        private final ClusterEndpoint endpoint;
        private final ConcurrentMap<Long, CompletableFuture<SubmitResponse>> inFlight = new ConcurrentHashMap<>();
        private final Bootstrap clientBootstrap;
        private volatile Channel channel;
        private final Object connectLock = new Object();

        private EndpointClient(ClusterEndpoint endpoint) {
            this.endpoint = endpoint;
            this.clientBootstrap = new Bootstrap()
                .group(ioGroup)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.SO_KEEPALIVE, true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, requestTimeoutMs)
                .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new LengthFieldBasedFrameDecoder(16 * 1024 * 1024, 0, 4, 0, 4));
                        ch.pipeline().addLast(MetadataWireCodec.decoder());
                        ch.pipeline().addLast(new LengthFieldPrepender(4));
                        ch.pipeline().addLast(MetadataWireCodec.encoder());
                        ch.pipeline().addLast(new MultiplexedResponseHandler(inFlight));
                    }
                });
        }

        private CompletableFuture<SubmitResponse> sendAsync(long reqId, MetadataWireMessage message, int timeoutMs) {
            if (inFlight.size() >= MAX_IN_FLIGHT_PER_ENDPOINT) {
                return CompletableFuture.completedFuture(null);
            }
            Channel ch = ensureChannel();
            if (ch == null || !ch.isActive()) {
                return CompletableFuture.completedFuture(null);
            }
            CompletableFuture<SubmitResponse> future = new CompletableFuture<>();
            inFlight.put(reqId, future);
            future.orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .whenComplete((ignored, error) -> inFlight.remove(reqId, future));

            ch.writeAndFlush(message).addListener((ChannelFutureListener) writeFuture -> {
                if (!writeFuture.isSuccess()) {
                    CompletableFuture<SubmitResponse> removed = inFlight.remove(reqId);
                    if (removed != null) {
                        removed.complete(null);
                    }
                }
            });
            return future;
        }

        private Channel ensureChannel() {
            Channel current = this.channel;
            if (current != null && current.isActive()) {
                return current;
            }
            synchronized (connectLock) {
                current = this.channel;
                if (current != null && current.isActive()) {
                    return current;
                }
                if (closed.get()) {
                    return null;
                }
                try {
                    ChannelFuture connectFuture = clientBootstrap.connect(endpoint.host(), endpoint.port()).syncUninterruptibly();
                    Channel connected = connectFuture.channel();
                    connected.closeFuture().addListener(close -> {
                        if (this.channel == connected) {
                            this.channel = null;
                        }
                        failAllPending(inFlight);
                    });
                    this.channel = connected;
                    return connected;
                } catch (Exception exception) {
                    LOG.warning("[CLUSTER][REPLICANT][NETTY] connect failed endpoint=" + endpoint
                        + ", error=" + exception.getMessage());
                    this.channel = null;
                    return null;
                }
            }
        }

        private void close() {
            failAllPending(inFlight);
            Channel ch = this.channel;
            this.channel = null;
            if (ch != null) {
                ch.close();
            }
        }
    }

    private static void failAllPending(ConcurrentMap<Long, CompletableFuture<SubmitResponse>> inFlight) {
        for (Map.Entry<Long, CompletableFuture<SubmitResponse>> entry : inFlight.entrySet()) {
            if (inFlight.remove(entry.getKey(), entry.getValue())) {
                entry.getValue().complete(null);
            }
        }
    }

    private static final class MultiplexedResponseHandler extends SimpleChannelInboundHandler<MetadataWireMessage> {
        private final ConcurrentMap<Long, CompletableFuture<SubmitResponse>> inFlight;

        private MultiplexedResponseHandler(ConcurrentMap<Long, CompletableFuture<SubmitResponse>> inFlight) {
            this.inFlight = inFlight;
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, MetadataWireMessage message) {
            if (message == null || message.type() != MetadataMessageType.SUBMIT_RESPONSE) {
                return;
            }
            CompletableFuture<SubmitResponse> future = inFlight.remove(message.requestId());
            if (future != null) {
                future.complete(new SubmitResponse(
                    message.success(),
                    message.logIndex(),
                    message.leaderEndpoint()
                ));
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            failAllPending(inFlight);
            ctx.close();
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            failAllPending(inFlight);
            super.channelInactive(ctx);
        }
    }

    private record LeaderHint(String endpoint, long updatedAtMs, int failures) {
    }

    private record SubmitResponse(boolean success, long logIndex, String leaderEndpoint) {
    }
}
