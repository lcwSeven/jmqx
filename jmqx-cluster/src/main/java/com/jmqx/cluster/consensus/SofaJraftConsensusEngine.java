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

package com.jmqx.cluster.consensus;

import com.alipay.sofa.jraft.Closure;
import com.alipay.sofa.jraft.JRaftUtils;
import com.alipay.sofa.jraft.Node;
import com.alipay.sofa.jraft.RaftGroupService;
import com.alipay.sofa.jraft.Status;
import com.alipay.sofa.jraft.conf.Configuration;
import com.alipay.sofa.jraft.core.StateMachineAdapter;
import com.alipay.sofa.jraft.entity.PeerId;
import com.alipay.sofa.jraft.entity.Task;
import com.alipay.sofa.jraft.error.RaftError;
import com.alipay.sofa.jraft.option.NodeOptions;
import com.alipay.sofa.jraft.rpc.RaftRpcServerFactory;
import com.alipay.sofa.jraft.rpc.RpcServer;
import com.alipay.sofa.jraft.storage.snapshot.SnapshotReader;
import com.alipay.sofa.jraft.storage.snapshot.SnapshotWriter;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataLogApplier;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SOFAJRaft-based Multi-Raft consensus engine.
 * All shards (control / route-0..K / session-0..K) share a single RpcServer port and timer pool,
 * and expose a uniformly increasing log sequence via a node-level monotonic {@code globalSequence},
 * compatible with downstream read-model idempotency gating and RLOG replication.
 */
public final class SofaJraftConsensusEngine implements ConsensusEngine {
    private static final Logger LOG = Logger.getLogger(SofaJraftConsensusEngine.class.getName());

    private final ConsensusShardRouter router;
    private final String serverId;
    private final String initialConf;
    private final String dataPath;
    private final int electionTimeoutMs;
    private final int snapshotIntervalSecs;
    private final int submitTimeoutMs;
    private final List<MetadataLogApplier> appliers = new CopyOnWriteArrayList<>();
    private final AtomicLong globalSequence = new AtomicLong(0L);
    private final Object applyLock = new Object();
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final ConcurrentMap<String, ShardHandle> shards = new ConcurrentHashMap<>();
    private volatile RpcServer sharedRpcServer;

    public SofaJraftConsensusEngine(
            String baseGroupId,
            String serverId,
            String initialConf,
            String dataPath,
            int routeShards,
            int sessionShards,
            int electionTimeoutMs,
            int snapshotIntervalSecs,
            int submitTimeoutMs
    ) {
        this.router = new ConsensusShardRouter(baseGroupId, routeShards, sessionShards);
        this.serverId = serverId;
        this.initialConf = initialConf;
        this.dataPath = (dataPath == null || dataPath.isBlank()) ? "data/raft-metadata" : dataPath;
        this.electionTimeoutMs = Math.max(300, electionTimeoutMs);
        // 0 disables raft snapshots. The projections are in-memory and rebuilt by replaying the log,
        // so an (empty) snapshot would only truncate log entries whose state was never persisted.
        this.snapshotIntervalSecs = Math.max(0, snapshotIntervalSecs);
        this.submitTimeoutMs = Math.max(300, submitTimeoutMs);
    }

    public ConsensusShardRouter router() {
        return router;
    }

    @Override
    public void registerApplier(MetadataLogApplier applier) {
        if (applier != null) {
            appliers.add(applier);
        }
    }

    @Override
    public List<String> groupIds() {
        return router.allGroupIds();
    }

    @Override
    public boolean isStarted() {
        return started.get();
    }

    @Override
    public void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        try {
            PeerId peerId = JRaftUtils.getPeerId(serverId);
            Configuration conf = JRaftUtils.getConfiguration(initialConf);
            RpcServer rpcServer = RaftRpcServerFactory.createAndStartRaftRpcServer(peerId.getEndpoint());
            this.sharedRpcServer = rpcServer;

            for (String shardGroupId : router.allGroupIds()) {
                Path shardDir = router.isMultiRaft() ? Path.of(dataPath, shardGroupId) : Path.of(dataPath);
                Files.createDirectories(shardDir.resolve("log"));
                Files.createDirectories(shardDir.resolve("meta"));
                Files.createDirectories(shardDir.resolve("snapshot"));

                NodeOptions options = new NodeOptions();
                options.setFsm(new ShardFsm(shardGroupId, appliers, globalSequence, applyLock));
                options.setInitialConf(conf);
                options.setElectionTimeoutMs(electionTimeoutMs);
                options.setSnapshotIntervalSecs(snapshotIntervalSecs);
                options.setSharedTimerPool(true);
                options.setSharedElectionTimer(true);
                options.setSharedVoteTimer(true);
                options.setSharedStepDownTimer(true);
                options.setSharedSnapshotTimer(true);
                options.setLogUri(shardDir.resolve("log").toString());
                options.setRaftMetaUri(shardDir.resolve("meta").toString());
                options.setSnapshotUri(shardDir.resolve("snapshot").toString());

                RaftGroupService service = new RaftGroupService(shardGroupId, peerId, options, rpcServer, true);
                Node node = service.start(false);
                shards.put(shardGroupId, new ShardHandle(service, node));
            }
            LOG.info(() -> "[CLUSTER][CORE][MULTI-RAFT] started groups=" + router.allGroupIds()
                    + ", serverId=" + serverId + ", initialConf=" + initialConf + ", dataPath=" + dataPath);
        } catch (Exception exception) {
            started.set(false);
            stopResources();
            throw new IllegalStateException("failed to start sofa-jraft multi-raft consensus engine", exception);
        }
    }

    @Override
    public void stop() {
        if (!started.compareAndSet(true, false)) {
            return;
        }
        stopResources();
        LOG.info("[CLUSTER][CORE][MULTI-RAFT] stopped");
    }

    @Override
    public long submit(MetadataCommand command) {
        if (command == null || !started.get()) {
            return -1L;
        }
        String groupId = router.routeGroupId(command);
        ShardHandle handle = shards.get(groupId);
        if (handle == null || handle.node() == null) {
            return -1L;
        }
        try {
            return applyToShard(groupId, handle.node(), MetadataCommandCodec.encodeSingle(command))
                    .get(submitTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return -1L;
        } catch (Exception exception) {
            LOG.warning(() -> "[CLUSTER][CORE][MULTI-RAFT] submit failed group=" + groupId + ", error=" + exception.getMessage());
            return -1L;
        }
    }

    @Override
    public long submitBatch(List<MetadataCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            return 0L;
        }
        if (!started.get()) {
            return -1L;
        }
        if (commands.size() == 1) {
            return submit(commands.get(0));
        }
        Map<String, List<MetadataCommand>> byShard = new LinkedHashMap<>();
        for (MetadataCommand command : commands) {
            if (command == null) {
                continue;
            }
            String groupId = router.routeGroupId(command);
            byShard.computeIfAbsent(groupId, ignored -> new ArrayList<>()).add(command);
        }
        if (byShard.isEmpty()) {
            return 0L;
        }
        List<CompletableFuture<Long>> futures = new ArrayList<>(byShard.size());
        for (Map.Entry<String, List<MetadataCommand>> entry : byShard.entrySet()) {
            String groupId = entry.getKey();
            ShardHandle handle = shards.get(groupId);
            if (handle == null || handle.node() == null) {
                return -1L;
            }
            futures.add(applyToShard(groupId, handle.node(), MetadataCommandCodec.encodeBatch(entry.getValue())));
        }
        long maxSeq = -1L;
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(submitTimeoutMs);
        for (CompletableFuture<Long> future : futures) {
            long remainingNanos = Math.max(1L, deadlineNanos - System.nanoTime());
            try {
                long committed = future.get(remainingNanos, TimeUnit.NANOSECONDS);
                if (committed < 0L) {
                    return -1L;
                }
                maxSeq = Math.max(maxSeq, committed);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return -1L;
            } catch (Exception exception) {
                LOG.warning(() -> "[CLUSTER][CORE][MULTI-RAFT] submitBatch failed error=" + exception.getMessage());
                return -1L;
            }
        }
        return maxSeq;
    }

    @Override
    public String leaderEndpoint(MetadataCommand command) {
        String groupId = command == null ? router.controlGroupId() : router.routeGroupId(command);
        ShardHandle handle = shards.get(groupId);
        if (handle == null || handle.node() == null) {
            return null;
        }
        PeerId leader = handle.node().getLeaderId();
        if (leader == null || leader.getEndpoint() == null) {
            return null;
        }
        return leader.getEndpoint().toString();
    }

    private CompletableFuture<Long> applyToShard(String groupId, Node node, byte[] payload) {
        CompletableFuture<Long> future = new CompletableFuture<>();
        Task task = new Task();
        task.setData(ByteBuffer.wrap(payload));
        task.setDone((Closure) status -> {
            if (status == null || status.isOk()) {
                future.complete(globalSequence.get());
                return;
            }
            future.complete(-1L);
            if (status.getRaftError() == RaftError.EPERM) {
                LOG.fine(() -> "[CLUSTER][CORE][MULTI-RAFT] rejected non-leader group=" + groupId);
            } else {
                LOG.warning(() -> "[CLUSTER][CORE][MULTI-RAFT] closure error group=" + groupId
                        + ", code=" + status.getCode() + ", msg=" + status.getErrorMsg());
            }
        });
        node.apply(task);
        return future;
    }

    private void stopResources() {
        for (ShardHandle handle : shards.values()) {
            if (handle.node() != null) {
                try {
                    handle.node().shutdown();
                } catch (Exception ignored) {
                }
            }
        }
        for (ShardHandle handle : shards.values()) {
            if (handle.service() != null) {
                try {
                    handle.service().shutdown();
                } catch (Exception ignored) {
                }
            }
        }
        shards.clear();
        RpcServer server = this.sharedRpcServer;
        this.sharedRpcServer = null;
        if (server != null) {
            try {
                server.shutdown();
            } catch (Exception ignored) {
            }
        }
    }

    private record ShardHandle(RaftGroupService service, Node node) {
    }

    private static final class ShardFsm extends StateMachineAdapter {
        private final String groupId;
        private final List<MetadataLogApplier> appliers;
        private final AtomicLong globalSequence;
        private final Object applyLock;

        private ShardFsm(
            String groupId,
            List<MetadataLogApplier> appliers,
            AtomicLong globalSequence,
            Object applyLock
        ) {
            this.groupId = groupId;
            this.appliers = appliers;
            this.globalSequence = globalSequence;
            this.applyLock = applyLock;
        }

        @Override
        public void onApply(com.alipay.sofa.jraft.Iterator iterator) {
            while (iterator.hasNext()) {
                List<MetadataCommand> commands = MetadataCommandCodec.decodeBatch(iterator.getData());
                synchronized (applyLock) {
                    for (MetadataCommand command : commands) {
                        if (command == null) {
                            continue;
                        }
                        long seq = globalSequence.incrementAndGet();
                        for (MetadataLogApplier applier : appliers) {
                            try {
                                applier.apply(seq, command);
                            } catch (Exception exception) {
                                LOG.log(Level.WARNING, "[CLUSTER][CORE][MULTI-RAFT] apply callback failed group=" + groupId, exception);
                            }
                        }
                    }
                }
                Closure done = iterator.done();
                if (done != null) {
                    done.run(Status.OK());
                }
                iterator.next();
            }
        }

        /**
         * Snapshots are refused on purpose. The state machine is a set of in-memory projections that is
         * rebuilt by replaying the raft log on restart; reporting OK here without persisting anything
         * made JRaft advance its snapshot index and truncate the log prefix, so every command before the
         * snapshot was lost for good after a restart. Refusing keeps the log intact; set
         * {@code snapshotIntervalSecs} to 0 to not even schedule the attempt.
         */
        @Override
        public void onSnapshotSave(SnapshotWriter writer, Closure done) {
            done.run(new Status(RaftError.EINVAL, "snapshot not supported: state is rebuilt by replaying the raft log"));
        }

        /**
         * Only reached for a snapshot written by an older build. Those snapshots carry no state, so there
         * is nothing to restore; the log after the snapshot index is replayed as usual.
         */
        @Override
        public boolean onSnapshotLoad(SnapshotReader reader) {
            return true;
        }
    }
}
