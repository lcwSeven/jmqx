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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
    private final SnapshotCounters snapshotCounters = new SnapshotCounters();
    private volatile ExecutorService snapshotExecutor;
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
        // 0 disables periodic snapshots; positive values enable compacted state machine snapshots and log truncation.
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
    public ConsensusSnapshotMetrics snapshotMetrics() {
        return snapshotCounters.snapshot();
    }

    public int compactedEntryCount() {
        int total = 0;
        for (ShardHandle handle : shards.values()) {
            total += handle.fsm().compactedSize();
        }
        return total;
    }

    public CompletableFuture<Boolean> triggerSnapshot(String groupId) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        if (!started.get()) {
            future.complete(false);
            return future;
        }
        ShardHandle handle = shards.get(groupId);
        if (handle == null || handle.node() == null) {
            future.complete(false);
            return future;
        }
        handle.node().snapshot((Closure) status -> {
            if (status == null || status.isOk()) {
                future.complete(true);
                return;
            }
            LOG.warning(() -> "[CLUSTER][CORE][MULTI-RAFT] manual snapshot failed group=" + groupId
                + ", code=" + status.getCode() + ", msg=" + status.getErrorMsg());
            future.complete(false);
        });
        return future;
    }

    public CompletableFuture<Boolean> triggerSnapshots() {
        if (!started.get() || shards.isEmpty()) {
            return CompletableFuture.completedFuture(false);
        }
        List<CompletableFuture<Boolean>> futures = new ArrayList<>(shards.size());
        for (String groupId : router.allGroupIds()) {
            futures.add(triggerSnapshot(groupId));
        }
        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
            .thenApply(ignored -> {
                for (CompletableFuture<Boolean> future : futures) {
                    if (!Boolean.TRUE.equals(future.join())) {
                        return false;
                    }
                }
                return true;
            });
    }

    public boolean transferLeadership(String groupId, String targetServerId) {
        if (!started.get() || targetServerId == null || targetServerId.isBlank()) {
            return false;
        }
        ShardHandle handle = shards.get(groupId);
        if (handle == null || handle.node() == null) {
            return false;
        }
        Status status = handle.node().transferLeadershipTo(JRaftUtils.getPeerId(targetServerId));
        return status != null && status.isOk();
    }

    @Override
    public void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        try {
            AtomicInteger threadSeq = new AtomicInteger(1);
            this.snapshotExecutor = Executors.newFixedThreadPool(2, runnable -> {
                Thread thread = new Thread(runnable, "jmqx-raft-snapshot-" + threadSeq.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            });
            PeerId peerId = JRaftUtils.getPeerId(serverId);
            Configuration conf = JRaftUtils.getConfiguration(initialConf);
            RpcServer rpcServer = RaftRpcServerFactory.createAndStartRaftRpcServer(peerId.getEndpoint());
            this.sharedRpcServer = rpcServer;

            for (String shardGroupId : router.allGroupIds()) {
                Path shardDir = router.isMultiRaft() ? Path.of(dataPath, shardGroupId) : Path.of(dataPath);
                Files.createDirectories(shardDir.resolve("log"));
                Files.createDirectories(shardDir.resolve("meta"));
                Files.createDirectories(shardDir.resolve("snapshot"));

                ShardFsm fsm = new ShardFsm(shardGroupId, appliers, globalSequence, applyLock, snapshotExecutor, snapshotCounters);
                NodeOptions options = new NodeOptions();
                options.setFsm(fsm);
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
                shards.put(shardGroupId, new ShardHandle(service, node, fsm));
            }
            LOG.info(() -> "[CLUSTER][CORE][MULTI-RAFT] started groups=" + router.allGroupIds()
                    + ", serverId=" + serverId + ", initialConf=" + initialConf
                    + ", snapshotIntervalSecs=" + snapshotIntervalSecs + ", dataPath=" + dataPath);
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
            if (handle.node() != null) {
                try {
                    handle.node().join();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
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
        ExecutorService executor = this.snapshotExecutor;
        this.snapshotExecutor = null;
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(5L, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException ignored) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private record ShardHandle(RaftGroupService service, Node node, ShardFsm fsm) {
    }

    private static final class SnapshotCounters {
        private final AtomicLong saveSuccess = new AtomicLong();
        private final AtomicLong saveFailure = new AtomicLong();
        private final AtomicLong loadSuccess = new AtomicLong();
        private final AtomicLong loadFailure = new AtomicLong();
        private final AtomicLong lastEntries = new AtomicLong();
        private final AtomicLong lastDurationMs = new AtomicLong();

        ConsensusSnapshotMetrics snapshot() {
            return new ConsensusSnapshotMetrics(
                saveSuccess.get(),
                saveFailure.get(),
                loadSuccess.get(),
                loadFailure.get(),
                lastEntries.get(),
                lastDurationMs.get()
            );
        }
    }

    private static final class ShardFsm extends StateMachineAdapter {
        private final String groupId;
        private final List<MetadataLogApplier> appliers;
        private final AtomicLong globalSequence;
        private final Object applyLock;
        private final ExecutorService snapshotExecutor;
        private final SnapshotCounters snapshotCounters;
        private final CompactedMetadataState state = new CompactedMetadataState();

        private ShardFsm(
            String groupId,
            List<MetadataLogApplier> appliers,
            AtomicLong globalSequence,
            Object applyLock,
            ExecutorService snapshotExecutor,
            SnapshotCounters snapshotCounters
        ) {
            this.groupId = groupId;
            this.appliers = appliers;
            this.globalSequence = globalSequence;
            this.applyLock = applyLock;
            this.snapshotExecutor = snapshotExecutor;
            this.snapshotCounters = snapshotCounters;
        }

        int compactedSize() {
            return state.size();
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
                        state.apply(command);
                        long seq = globalSequence.incrementAndGet();
                        dispatchToAppliers(seq, command);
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
         * Captures the compacted shard state synchronously on the FSM thread, then serializes and
         * fsyncs the CRC32-verified snapshot file asynchronously on {@code snapshotExecutor}.
         */
        @Override
        public void onSnapshotSave(SnapshotWriter writer, Closure done) {
            long startNs = System.nanoTime();
            CompactedMetadataState.SnapshotData snapshotData = state.captureSnapshot();
            Path snapshotDir = Path.of(writer.getPath());
            snapshotExecutor.execute(() -> {
                try {
                    MetadataSnapshotCodec.writeAtomic(snapshotDir, snapshotData);
                    if (!writer.addFile(MetadataSnapshotCodec.SNAPSHOT_FILE_NAME)) {
                        snapshotCounters.saveFailure.incrementAndGet();
                        done.run(new Status(RaftError.EIO, "failed to register snapshot file"));
                        return;
                    }
                    long elapsedMs = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startNs));
                    snapshotCounters.saveSuccess.incrementAndGet();
                    snapshotCounters.lastEntries.set(snapshotData.commands().size());
                    snapshotCounters.lastDurationMs.set(elapsedMs);
                    LOG.info(() -> "[CLUSTER][CORE][MULTI-RAFT] snapshot saved group=" + groupId
                        + ", entries=" + snapshotData.commands().size()
                        + ", appliedCommands=" + snapshotData.appliedCommandCount()
                        + ", durationMs=" + elapsedMs);
                    done.run(Status.OK());
                } catch (Exception exception) {
                    snapshotCounters.saveFailure.incrementAndGet();
                    LOG.log(Level.WARNING, "[CLUSTER][CORE][MULTI-RAFT] snapshot save failed group=" + groupId, exception);
                    done.run(new Status(RaftError.EIO, "snapshot save failed: " + exception.getMessage()));
                }
            });
        }

        /**
         * Verifies and loads the compacted snapshot, emitting compensating deletions for any stale
         * entries absent from the incoming snapshot before replaying all live commands downstream.
         */
        @Override
        public boolean onSnapshotLoad(SnapshotReader reader) {
            Path snapshotFile = Path.of(reader.getPath(), MetadataSnapshotCodec.SNAPSHOT_FILE_NAME);
            if (reader.getFileMeta(MetadataSnapshotCodec.SNAPSHOT_FILE_NAME) == null
                && !Files.exists(snapshotFile)
                && (reader.listFiles() == null || reader.listFiles().isEmpty())) {
                LOG.warning(() -> "[CLUSTER][CORE][MULTI-RAFT] legacy empty snapshot encountered group=" + groupId
                    + "; continuing with log replay");
                return true;
            }
            try {
                CompactedMetadataState.SnapshotData loaded = MetadataSnapshotCodec.readVerified(snapshotFile);
                synchronized (applyLock) {
                    List<MetadataCommand> replay = state.replaceFromSnapshot(loaded);
                    for (MetadataCommand command : replay) {
                        if (command == null) {
                            continue;
                        }
                        long seq = globalSequence.incrementAndGet();
                        dispatchToAppliers(seq, command);
                    }
                }
                snapshotCounters.loadSuccess.incrementAndGet();
                snapshotCounters.lastEntries.set(loaded.commands().size());
                LOG.info(() -> "[CLUSTER][CORE][MULTI-RAFT] snapshot loaded group=" + groupId
                    + ", entries=" + loaded.commands().size()
                    + ", appliedCommands=" + loaded.appliedCommandCount());
                return true;
            } catch (Exception exception) {
                snapshotCounters.loadFailure.incrementAndGet();
                LOG.log(Level.WARNING, "[CLUSTER][CORE][MULTI-RAFT] snapshot load failed group=" + groupId, exception);
                return false;
            }
        }

        private void dispatchToAppliers(long seq, MetadataCommand command) {
            for (MetadataLogApplier applier : appliers) {
                try {
                    applier.apply(seq, command);
                } catch (Exception exception) {
                    LOG.log(Level.WARNING, "[CLUSTER][CORE][MULTI-RAFT] apply callback failed group=" + groupId, exception);
                }
            }
        }
    }
}
