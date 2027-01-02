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

package com.jmqx.cluster.core;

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
import com.alipay.sofa.jraft.storage.snapshot.SnapshotReader;
import com.alipay.sofa.jraft.storage.snapshot.SnapshotWriter;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataLogApplier;
import com.jmqx.cluster.consensus.CompactedMetadataState;
import com.jmqx.cluster.consensus.ConsensusEngine;
import com.jmqx.cluster.consensus.ConsensusSnapshotMetrics;
import com.jmqx.cluster.consensus.MetadataSnapshotCodec;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SOFAJRaft metadata write gateway.
 * Uses JRaft's built-in log storage to ensure consistent replication and persistence of metadata commands.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public class SofaJraftMetadataCommandGateway implements ConsensusEngine {
    private static final Logger LOG = Logger.getLogger(SofaJraftMetadataCommandGateway.class.getName());

    /** Raft group identifier. */
    private final String groupId;
    /** Current node serverId (ip:port). */
    private final String serverId;
    /** Initial cluster configuration (multiple ip:port entries). */
    private final String initialConf;
    /** Root path of the Raft data directory. */
    private final String dataPath;
    /** Election timeout in milliseconds. */
    private final int electionTimeoutMs;
    /** Snapshot interval in seconds. */
    private final int snapshotIntervalSecs;
    /** Commit wait timeout in milliseconds. */
    private final int submitTimeoutMs;
    /** Log apply callback list (read-model projectors). */
    private final List<MetadataLogApplier> appliers = new CopyOnWriteArrayList<>();
    /** Last applied log index. */
    private final AtomicLong lastAppliedLogIndex = new AtomicLong(0L);
    /** Component startup state. */
    private final AtomicBoolean started = new AtomicBoolean(false);
    /** Snapshot lifecycle counters. */
    private final AtomicLong snapshotSaveSuccess = new AtomicLong();
    private final AtomicLong snapshotSaveFailure = new AtomicLong();
    private final AtomicLong snapshotLoadSuccess = new AtomicLong();
    private final AtomicLong snapshotLoadFailure = new AtomicLong();
    private final AtomicLong lastSnapshotEntries = new AtomicLong();
    private final AtomicLong lastSnapshotDurationMs = new AtomicLong();

    /** Background executor for snapshot disk serialization. */
    private volatile ExecutorService snapshotExecutor;
    /** JRaft group service instance. */
    private RaftGroupService raftGroupService;
    /** JRaft node handle. */
    private Node node;

    public SofaJraftMetadataCommandGateway(
        String groupId,
        String serverId,
        String initialConf,
        String dataPath,
        int electionTimeoutMs,
        int snapshotIntervalSecs,
        int submitTimeoutMs
    ) {
        this.groupId = (groupId == null || groupId.isBlank()) ? "jmqx-metadata" : groupId;
        this.serverId = serverId;
        this.initialConf = initialConf;
        this.dataPath = (dataPath == null || dataPath.isBlank()) ? "data/raft-metadata" : dataPath;
        this.electionTimeoutMs = Math.max(300, electionTimeoutMs);
        this.snapshotIntervalSecs = Math.max(0, snapshotIntervalSecs);
        this.submitTimeoutMs = Math.max(300, submitTimeoutMs);
    }

    @Override
    public void registerApplier(MetadataLogApplier applier) {
        if (applier == null) {
            return;
        }
        appliers.add(applier);
    }

    @Override
    public List<String> groupIds() {
        return List.of(groupId);
    }

    @Override
    public boolean isStarted() {
        return started.get();
    }

    @Override
    public ConsensusSnapshotMetrics snapshotMetrics() {
        return new ConsensusSnapshotMetrics(
            snapshotSaveSuccess.get(),
            snapshotSaveFailure.get(),
            snapshotLoadSuccess.get(),
            snapshotLoadFailure.get(),
            lastSnapshotEntries.get(),
            lastSnapshotDurationMs.get()
        );
    }

    public CompletableFuture<Boolean> triggerSnapshot() {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        if (!started.get() || node == null) {
            future.complete(false);
            return future;
        }
        node.snapshot((Closure) status -> future.complete(status == null || status.isOk()));
        return future;
    }

    @Override
    public void start() {
        // Allow starting only once to avoid re-initializing underlying Raft resources.
        if (!started.compareAndSet(false, true)) {
            return;
        }
        try {
            // Prepare Raft log, metadata, and snapshot directories.
            ensureRaftDataDirs();
            snapshotExecutor = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "jmqx-raft-legacy-snapshot");
                thread.setDaemon(true);
                return thread;
            });
            PeerId peerId = JRaftUtils.getPeerId(serverId);
            Configuration conf = JRaftUtils.getConfiguration(initialConf);
            NodeOptions options = new NodeOptions();
            // Register state machine: all committed logs are eventually replayed sequentially here.
            options.setFsm(new MetadataFsm(
                groupId,
                appliers,
                lastAppliedLogIndex,
                snapshotExecutor,
                snapshotSaveSuccess,
                snapshotSaveFailure,
                snapshotLoadSuccess,
                snapshotLoadFailure,
                lastSnapshotEntries,
                lastSnapshotDurationMs
            ));
            options.setInitialConf(conf);
            options.setElectionTimeoutMs(electionTimeoutMs);
            options.setSnapshotIntervalSecs(snapshotIntervalSecs);
            options.setLogUri(Path.of(dataPath, "log").toString());
            options.setRaftMetaUri(Path.of(dataPath, "meta").toString());
            options.setSnapshotUri(Path.of(dataPath, "snapshot").toString());
            raftGroupService = new RaftGroupService(groupId, peerId, options);
            node = raftGroupService.start();
            LOG.info(() -> "[CLUSTER][CORE][RAFT] started groupId=" + groupId + ", serverId=" + serverId
                + ", initialConf=" + initialConf + ", dataPath=" + dataPath);
        } catch (Exception exception) {
            started.set(false);
            throw new IllegalStateException("failed to start sofa-jraft metadata gateway", exception);
        }
    }

    @Override
    public void stop() {
        // Perform shutdown only once to prevent state corruption from concurrent shutdowns.
        if (!started.compareAndSet(true, false)) {
            return;
        }
        // Shut down Node before GroupService, following JRaft resource release order.
        if (node != null) {
            node.shutdown();
            node = null;
        }
        if (raftGroupService != null) {
            raftGroupService.shutdown();
            raftGroupService = null;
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
        LOG.info("[CLUSTER][CORE][RAFT] stopped");
    }

    @Override
    public long submit(MetadataCommand command) {
        // Fail immediately on invalid command or when the node is not ready.
        if (command == null || !started.get() || node == null) {
            return -1L;
        }
        CompletableFuture<Long> future = new CompletableFuture<>();
        try {
            // Encode business command to binary and submit it to the Raft log.
            Task task = new Task();
            task.setData(ByteBuffer.wrap(CommandCodec.encode(command)));
            // The done callback fires once log commit completes to populate the result.
            task.setDone((Closure) status -> handleClosure(status, future));
            node.apply(task);
            // Block waiting for the commit result; return failure on timeout.
            return future.get(submitTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return -1L;
        } catch (Exception exception) {
            LOG.warning("[CLUSTER][CORE][RAFT] submit failed, error=" + exception.getMessage());
            return -1L;
        }
    }

    /**
     * Returns the currently known leader address in host:port format.
     * Follower nodes can use this address to guide client redirection.
     *
     * @author liucaiwen
     * @date 2026/4/9
     */
    @Override
    public String leaderEndpoint(MetadataCommand command) {
        return leaderEndpoint();
    }

    @Override
    public String leaderEndpoint() {
        if (node == null) {
            return null;
        }
        PeerId leader = node.getLeaderId();
        if (leader == null || leader.getEndpoint() == null) {
            return null;
        }
        return leader.getEndpoint().toString();
    }

    private void handleClosure(Status status, CompletableFuture<Long> future) {
        // Return the current applied index on commit success as the commit confirmation position.
        if (status == null || status.isOk()) {
            future.complete(lastAppliedLogIndex.get());
            return;
        }
        future.complete(-1L);
        if (status.getRaftError() == RaftError.EPERM) {
            LOG.warning("[CLUSTER][CORE][RAFT] submit rejected because node is not leader");
            return;
        }
        LOG.warning("[CLUSTER][CORE][RAFT] submit closure error, code="
            + status.getCode() + ", message=" + status.getErrorMsg());
    }

    private void ensureRaftDataDirs() throws Exception {
        Files.createDirectories(Path.of(dataPath, "log"));
        Files.createDirectories(Path.of(dataPath, "meta"));
        Files.createDirectories(Path.of(dataPath, "snapshot"));
    }

    /**
     * Metadata state machine.
     * Applies commands in Raft commit order and invokes read-model updaters.
     *
     * @author liucaiwen
     * @date 2026/4/9
     */
    private static final class MetadataFsm extends StateMachineAdapter {
        private final String groupId;
        private final List<MetadataLogApplier> appliers;
        private final AtomicLong lastAppliedLogIndex;
        private final ExecutorService snapshotExecutor;
        private final AtomicLong saveSuccess;
        private final AtomicLong saveFailure;
        private final AtomicLong loadSuccess;
        private final AtomicLong loadFailure;
        private final AtomicLong lastEntries;
        private final AtomicLong lastDurationMs;
        private final CompactedMetadataState state = new CompactedMetadataState();

        private MetadataFsm(
            String groupId,
            List<MetadataLogApplier> appliers,
            AtomicLong lastAppliedLogIndex,
            ExecutorService snapshotExecutor,
            AtomicLong saveSuccess,
            AtomicLong saveFailure,
            AtomicLong loadSuccess,
            AtomicLong loadFailure,
            AtomicLong lastEntries,
            AtomicLong lastDurationMs
        ) {
            this.groupId = groupId;
            this.appliers = appliers;
            this.lastAppliedLogIndex = lastAppliedLogIndex;
            this.snapshotExecutor = snapshotExecutor;
            this.saveSuccess = saveSuccess;
            this.saveFailure = saveFailure;
            this.loadSuccess = loadSuccess;
            this.loadFailure = loadFailure;
            this.lastEntries = lastEntries;
            this.lastDurationMs = lastDurationMs;
        }

        @Override
        public void onApply(com.alipay.sofa.jraft.Iterator iterator) {
            // Apply entries one by one in log order to preserve sequential consistency of metadata projections.
            while (iterator.hasNext()) {
                MetadataCommand command = CommandCodec.decode(iterator.getData());
                long logIndex = iterator.getIndex();
                if (command != null) {
                    state.apply(command);
                    // Broadcast command to all read-model projectors (global routing table, session deduplication, etc.).
                    for (MetadataLogApplier applier : appliers) {
                        try {
                            applier.apply(logIndex, command);
                        } catch (Exception exception) {
                            LOG.log(Level.WARNING, "[CLUSTER][CORE][RAFT] apply callback failed", exception);
                        }
                    }
                    lastAppliedLogIndex.updateAndGet(current -> Math.max(current, logIndex));
                }
                Closure done = iterator.done();
                if (done != null) {
                    // Notify JRaft that this log entry has finished state machine application.
                    done.run(Status.OK());
                }
                iterator.next();
            }
        }

        @Override
        public void onSnapshotSave(SnapshotWriter writer, Closure done) {
            long startNs = System.nanoTime();
            CompactedMetadataState.SnapshotData snapshotData = state.captureSnapshot();
            Path snapshotDir = Path.of(writer.getPath());
            snapshotExecutor.execute(() -> {
                try {
                    MetadataSnapshotCodec.writeAtomic(snapshotDir, snapshotData);
                    if (!writer.addFile(MetadataSnapshotCodec.SNAPSHOT_FILE_NAME)) {
                        saveFailure.incrementAndGet();
                        done.run(new Status(RaftError.EIO, "failed to register snapshot file"));
                        return;
                    }
                    long elapsedMs = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startNs));
                    saveSuccess.incrementAndGet();
                    lastEntries.set(snapshotData.commands().size());
                    lastDurationMs.set(elapsedMs);
                    done.run(Status.OK());
                } catch (Exception exception) {
                    saveFailure.incrementAndGet();
                    LOG.log(Level.WARNING, "[CLUSTER][CORE][RAFT] snapshot save failed group=" + groupId, exception);
                    done.run(new Status(RaftError.EIO, "snapshot save failed: " + exception.getMessage()));
                }
            });
        }

        @Override
        public boolean onSnapshotLoad(SnapshotReader reader) {
            Path snapshotFile = Path.of(reader.getPath(), MetadataSnapshotCodec.SNAPSHOT_FILE_NAME);
            if (reader.getFileMeta(MetadataSnapshotCodec.SNAPSHOT_FILE_NAME) == null
                && !Files.exists(snapshotFile)
                && (reader.listFiles() == null || reader.listFiles().isEmpty())) {
                LOG.warning(() -> "[CLUSTER][CORE][RAFT] legacy empty snapshot encountered group=" + groupId
                    + "; continuing with log replay");
                return true;
            }
            try {
                CompactedMetadataState.SnapshotData loaded = MetadataSnapshotCodec.readVerified(snapshotFile);
                List<MetadataCommand> replay = state.replaceFromSnapshot(loaded);
                long baseIndex = lastAppliedLogIndex.get();
                for (MetadataCommand command : replay) {
                    if (command == null) {
                        continue;
                    }
                    baseIndex = Math.max(baseIndex + 1L, 1L);
                    for (MetadataLogApplier applier : appliers) {
                        try {
                            applier.apply(baseIndex, command);
                        } catch (Exception exception) {
                            LOG.log(Level.WARNING, "[CLUSTER][CORE][RAFT] snapshot replay callback failed", exception);
                        }
                    }
                }
                lastAppliedLogIndex.set(baseIndex);
                loadSuccess.incrementAndGet();
                lastEntries.set(loaded.commands().size());
                return true;
            } catch (Exception exception) {
                loadFailure.incrementAndGet();
                LOG.log(Level.WARNING, "[CLUSTER][CORE][RAFT] snapshot load failed group=" + groupId, exception);
                return false;
            }
        }
    }

    /**
     * Metadata command codec.
     * Uses a lightweight binary format to avoid extra JSON dependencies.
     *
     * @author liucaiwen
     * @date 2026/4/9
     */
    private static final class CommandCodec {
        private static byte[] encode(MetadataCommand command) {
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream(256);
                DataOutputStream dataOutput = new DataOutputStream(out);
                writeNullable(dataOutput, command.namespace());
                writeNullable(dataOutput, command.operation());
                writeNullable(dataOutput, command.key());
                writeNullable(dataOutput, command.value());
                writeNullable(dataOutput, command.sourceNodeId());
                dataOutput.flush();
                return out.toByteArray();
            } catch (Exception exception) {
                throw new IllegalStateException("encode metadata command failed", exception);
            }
        }

        private static MetadataCommand decode(ByteBuffer buffer) {
            if (buffer == null) {
                return null;
            }
            try {
                ByteBuffer copy = buffer.slice();
                byte[] bytes = new byte[copy.remaining()];
                copy.get(bytes);
                DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
                return new MetadataCommand(
                    readNullable(input),
                    readNullable(input),
                    readNullable(input),
                    readNullable(input),
                    readNullable(input)
                );
            } catch (Exception exception) {
                LOG.warning("[CLUSTER][CORE][RAFT] decode metadata command failed: " + exception.getMessage());
                return null;
            }
        }

        private static void writeNullable(DataOutputStream out, String value) throws Exception {
            if (value == null) {
                out.writeBoolean(false);
                return;
            }
            out.writeBoolean(true);
            out.writeUTF(value);
        }

        private static String readNullable(DataInputStream input) throws Exception {
            if (!input.readBoolean()) {
                return null;
            }
            return input.readUTF();
        }
    }
}
