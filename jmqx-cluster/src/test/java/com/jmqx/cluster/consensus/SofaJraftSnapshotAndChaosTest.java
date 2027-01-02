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

import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SofaJraftSnapshotAndChaosTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldCompactMultiRaftStatePersistSnapshotsAndRecoverOnRestart() throws Exception {
        List<Integer> ports = allocateDistinctPorts(3);
        List<String> serverIds = ports.stream().map(p -> "127.0.0.1:" + p).toList();
        String initialConf = String.join(",", serverIds);

        List<SofaJraftConsensusEngine> engines = new ArrayList<>();
        List<CompactedMetadataState> mirrors = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            CompactedMetadataState mirror = new CompactedMetadataState();
            SofaJraftConsensusEngine engine = newMultiRaftEngine(
                "jmqx-snap-mr", serverIds.get(i), initialConf, tempDir.resolve("mr-" + i), 2, 2
            );
            engine.registerApplier((seq, cmd) -> mirror.apply(cmd));
            engines.add(engine);
            mirrors.add(mirror);
        }

        SofaJraftConsensusEngine restarted = null;
        try {
            engines.forEach(SofaJraftConsensusEngine::start);
            for (String groupId : engines.get(0).groupIds()) {
                assertNotNull(waitForLeaderEndpoint(engines, groupId, null, 30_000L), "no leader for " + groupId);
            }

            // Round 1: workload spanning control, route-0/1, and session-0/1 shards
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "alpha/1", null, "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "beta/2", null, "node-1"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "drop/me", null, "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "unregister", "drop/me", null, "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "ret/1", "0|0|djE=", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "ret/1", "1|0|djI=", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", "r-old", "{}", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "delete", "r-old", "", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", "r-live", "{\"ok\":true}", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "u-old", "h1", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "clear", "", "", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "u-live", "h2", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "sess-a", "100", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "sess-b", "200", "node-1"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "kick", "sess-b", "admin", "node-0"));

            for (int i = 0; i < 60; i++) {
                String n = "node-" + (i % 3);
                submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "upsert", n, "hb-" + i, n));
            }
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "remove", "node-2", "", "node-2"));

            waitUntil(() -> mirrors.stream().allMatch(m -> hasKey(m, ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "r-live")), 15_000L);

            // Trigger Snapshot #1 on all 3 nodes (5 shards each = 15 snapshots)
            for (SofaJraftConsensusEngine engine : engines) {
                assertTrue(engine.triggerSnapshots().get(30L, TimeUnit.SECONDS));
            }

            // Intervening writes across ALL 5 shards followed by Snapshot #2 to trigger log prefix compaction
            for (int i = 60; i < 120; i++) {
                String n = "node-" + (i % 2);
                submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "upsert", n, "hb-" + i, n));
            }
            submitToLeader(engines, probeForGroup(engines.get(0).router(), "jmqx-snap-mr-route-0"));
            submitToLeader(engines, probeForGroup(engines.get(0).router(), "jmqx-snap-mr-route-1"));
            submitToLeader(engines, probeForGroup(engines.get(0).router(), "jmqx-snap-mr-session-0"));
            submitToLeader(engines, probeForGroup(engines.get(0).router(), "jmqx-snap-mr-session-1"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "mid/snap", null, "node-1"));
            waitUntil(() -> mirrors.stream().allMatch(m -> hasKey(m, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "mid/snap")), 15_000L);
            for (SofaJraftConsensusEngine engine : engines) {
                assertTrue(engine.triggerSnapshots().get(30L, TimeUnit.SECONDS));
                assertTrue(engine.snapshotMetrics().saveSuccessCount() >= 10L,
                    "expected >= 10 saved snapshots, got " + engine.snapshotMetrics().saveSuccessCount());
                assertEquals(0L, engine.snapshotMetrics().saveFailureCount());
            }

            // Post-snapshot tail write
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "tail/write", null, "node-0"));

            // Verify snapshot files exist on disk for every shard of node-0
            List<Path> node0Snapshots = findSnapshotFiles(tempDir.resolve("mr-0"));
            assertTrue(node0Snapshots.size() >= 5, "expected at least 5 snapshot files on node-0, found " + node0Snapshots.size());

            // Restart node-0 from its original data directory with a fresh mirror
            engines.get(0).stop();
            waitForPortAvailable(ports.get(0), 10_000L);
            CompactedMetadataState restartedMirror = new CompactedMetadataState();
            List<MetadataCommand> replayedAll = new java.util.concurrent.CopyOnWriteArrayList<>();
            restarted = newMultiRaftEngine("jmqx-snap-mr", serverIds.get(0), initialConf, tempDir.resolve("mr-0"), 2, 2);
            restarted.registerApplier((seq, cmd) -> {
                replayedAll.add(cmd);
                restartedMirror.apply(cmd);
            });
            restarted.start();

            assertTrue(restarted.snapshotMetrics().loadSuccessCount() >= 5L,
                "expected all 5 shards to load snapshots on restart, got " + restarted.snapshotMetrics().loadSuccessCount());

            waitUntil(() -> hasKey(restartedMirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "alpha/1")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "beta/2")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "mid/snap")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "tail/write")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "ret/1")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "r-live")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "u-live")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.SESSION_NAMESPACE, "sess-a")
                && hasKey(restartedMirror, ClusterMetadataCommandApplier.SESSION_NAMESPACE, "sess-b"), 30_000L);

            // Deleted entries and ephemeral kick must NOT reappear after snapshot load
            assertFalse(hasKey(restartedMirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "drop/me"));
            assertFalse(hasKey(restartedMirror, ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "r-old"));
            assertFalse(hasKey(restartedMirror, ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "u-old"));
            assertFalse(hasKey(restartedMirror, ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "node-2"));
            assertTrue(replayedAll.stream().noneMatch(c ->
                ClusterMetadataCommandApplier.SESSION_NAMESPACE.equals(c.namespace()) && "kick".equals(c.operation())));
        } finally {
            if (restarted != null) {
                restarted.stop();
            }
            for (SofaJraftConsensusEngine engine : engines) {
                engine.stop();
            }
        }
    }

    @Test
    void shouldCatchUpLaggingFollowerViaInstallSnapshotAndSurviveBackToBackFailover() throws Exception {
        List<Integer> ports = allocateDistinctPorts(3);
        List<String> serverIds = ports.stream().map(p -> "127.0.0.1:" + p).toList();
        String initialConf = String.join(",", serverIds);
        String groupId = "jmqx-install-snap";

        List<SofaJraftConsensusEngine> engines = new ArrayList<>();
        List<CompactedMetadataState> mirrors = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            CompactedMetadataState mirror = new CompactedMetadataState();
            SofaJraftConsensusEngine engine = newMultiRaftEngine(
                groupId, serverIds.get(i), initialConf, tempDir.resolve("lag-" + i), 0, 0
            );
            engine.registerApplier((seq, cmd) -> mirror.apply(cmd));
            engines.add(engine);
            mirrors.add(mirror);
        }

        SofaJraftConsensusEngine rejoinedNode2 = null;
        try {
            engines.forEach(SofaJraftConsensusEngine::start);
            String initialLeaderEp = waitForLeaderEndpoint(engines, groupId, null, 30_000L);
            assertNotNull(initialLeaderEp);

            // Commit initial state on all 3 nodes
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "topic/stale", null, "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", "rule-stale", "{}", "node-0"));
            submitToLeader(engines, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "topic/keep", null, "node-0"));
            waitUntil(() -> mirrors.stream().allMatch(m ->
                hasKey(m, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/stale")
                    && hasKey(m, ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "rule-stale")
                    && hasKey(m, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/keep")), 15_000L);

            // Stop node-2 to force it to fall far behind
            engines.get(2).stop();
            List<SofaJraftConsensusEngine> quorum = List.of(engines.get(0), engines.get(1));
            String quorumLeaderEp = waitForLeaderEndpoint(quorum, groupId, null, 30_000L);
            assertNotNull(quorumLeaderEp);

            // Mutate + delete stale entries + trigger 2 snapshot rounds on quorum so old log prefix is truncated
            submitToLeader(quorum, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "unregister", "topic/stale", null, "node-0"));
            submitToLeader(quorum, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "delete", "rule-stale", "", "node-0"));
            submitToLeader(quorum, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "topic/after-outage-1", null, "node-1"));
            submitToLeader(quorum, new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", "rule-fresh", "{\"v\":2}", "node-1"));

            for (SofaJraftConsensusEngine engine : quorum) {
                assertTrue(engine.triggerSnapshots().get(30L, TimeUnit.SECONDS));
            }
            for (int i = 0; i < 30; i++) {
                submitToLeader(quorum, new MetadataCommand(ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "upsert", "node-0", "hb-" + i, "node-0"));
            }
            submitToLeader(quorum, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "topic/after-snap-1", null, "node-0"));
            for (SofaJraftConsensusEngine engine : quorum) {
                assertTrue(engine.triggerSnapshots().get(30L, TimeUnit.SECONDS));
            }
            submitToLeader(quorum, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "topic/after-snap-2", null, "node-1"));

            // Rejoin node-2 from its original stale data dir -> must catch up via InstallSnapshot
            waitForPortAvailable(ports.get(2), 10_000L);
            CompactedMetadataState node2Mirror = new CompactedMetadataState();
            rejoinedNode2 = newMultiRaftEngine(groupId, serverIds.get(2), initialConf, tempDir.resolve("lag-2"), 0, 0);
            rejoinedNode2.registerApplier((seq, cmd) -> node2Mirror.apply(cmd));
            rejoinedNode2.start();

            SofaJraftConsensusEngine finalNode2 = rejoinedNode2;
            waitUntil(() -> finalNode2.snapshotMetrics().loadSuccessCount() >= 1L
                && hasKey(node2Mirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/keep")
                && hasKey(node2Mirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/after-outage-1")
                && hasKey(node2Mirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/after-snap-1")
                && hasKey(node2Mirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/after-snap-2")
                && hasKey(node2Mirror, ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "rule-fresh"), 30_000L);

            assertFalse(hasKey(node2Mirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/stale"));
            assertFalse(hasKey(node2Mirror, ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "rule-stale"));

            // Back-to-back chaos failover: immediately kill the current leader
            List<SofaJraftConsensusEngine> allAlive = List.of(engines.get(0), engines.get(1), rejoinedNode2);
            String currentLeaderEp = waitForLeaderEndpoint(allAlive, groupId, null, 15_000L);
            assertNotNull(currentLeaderEp);
            int currentLeaderIdx = serverIds.indexOf(currentLeaderEp);
            allAlive.get(currentLeaderIdx).stop();

            List<SofaJraftConsensusEngine> finalPair = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                if (i != currentLeaderIdx) {
                    finalPair.add(allAlive.get(i));
                }
            }
            String secondLeaderEp = waitForLeaderEndpoint(finalPair, groupId, currentLeaderEp, 30_000L);
            assertNotNull(secondLeaderEp);
            assertNotEquals(currentLeaderEp, secondLeaderEp);

            submitToLeader(finalPair, new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "topic/after-second-failover", null, "survivor"));
            waitUntil(() -> hasKey(node2Mirror, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "topic/after-second-failover")
                || currentLeaderIdx == 2, 15_000L);
        } finally {
            if (rejoinedNode2 != null) {
                rejoinedNode2.stop();
            }
            for (SofaJraftConsensusEngine engine : engines) {
                engine.stop();
            }
        }
    }

    @Test
    void shouldRejectCorruptedSnapshotFileOnLoad() throws Exception {
        int port = allocateDistinctPorts(1).get(0);
        String serverId = "127.0.0.1:" + port;
        Path dataDir = tempDir.resolve("corrupt-node");

        SofaJraftConsensusEngine engine = newMultiRaftEngine("jmqx-corrupt", serverId, serverId, dataDir, 0, 0);
        engine.start();
        try {
            assertNotNull(waitForLeaderEndpoint(List.of(engine), "jmqx-corrupt", null, 15_000L));
            assertTrue(engine.submit(new MetadataCommand(
                ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "safe/topic", null, "node-0"
            )) > 0L);
            assertTrue(engine.triggerSnapshots().get(30L, TimeUnit.SECONDS));
        } finally {
            engine.stop();
        }

        List<Path> snapshots = findSnapshotFiles(dataDir);
        assertFalse(snapshots.isEmpty(), "expected snapshot file on disk");
        Path latest = snapshots.get(snapshots.size() - 1);
        byte[] bytes = Files.readAllBytes(latest);
        bytes[bytes.length / 2] ^= (byte) 0xFF;
        Files.write(latest, bytes);

        assertThrows(IOException.class, () -> MetadataSnapshotCodec.readVerified(latest));

        SofaJraftConsensusEngine restarted = newMultiRaftEngine("jmqx-corrupt", serverId, serverId, dataDir, 0, 0);
        try {
            waitForPortAvailable(port, 10_000L);
            try {
                restarted.start();
            } catch (RuntimeException ignored) {
                // JRaft may abort startup when FSM onSnapshotLoad returns false.
            }
            assertTrue(restarted.snapshotMetrics().loadFailureCount() >= 1L,
                "expected loadFailureCount >= 1 when snapshot file is corrupted, metrics=" + restarted.snapshotMetrics());
        } finally {
            restarted.stop();
        }
    }

    private static SofaJraftConsensusEngine newMultiRaftEngine(
        String groupId,
        String serverId,
        String initialConf,
        Path dataDir,
        int routeShards,
        int sessionShards
    ) {
        return new SofaJraftConsensusEngine(
            groupId,
            serverId,
            initialConf,
            dataDir.toString(),
            routeShards,
            sessionShards,
            800,
            0,
            5_000
        );
    }

    private static void submitToLeader(List<SofaJraftConsensusEngine> nodes, MetadataCommand cmd) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000L;
        while (System.currentTimeMillis() < deadline) {
            for (SofaJraftConsensusEngine node : nodes) {
                if (node.isStarted() && node.submit(cmd) >= 0L) {
                    return;
                }
            }
            Thread.sleep(50L);
        }
        throw new AssertionError("failed to submit command to leader: " + cmd);
    }

    private static MetadataCommand probeForGroup(ConsensusShardRouter router, String groupId) {
        if (groupId.contains("-route-")) {
            for (int i = 0; i < 64; i++) {
                MetadataCommand candidate = new MetadataCommand(
                    ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "probe-" + i, null, "p"
                );
                if (groupId.equals(router.routeGroupId(candidate))) {
                    return candidate;
                }
            }
        }
        if (groupId.contains("-session-")) {
            for (int i = 0; i < 64; i++) {
                MetadataCommand candidate = new MetadataCommand(
                    ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "probe-" + i, "0", "p"
                );
                if (groupId.equals(router.routeGroupId(candidate))) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static String waitForLeaderEndpoint(
        List<SofaJraftConsensusEngine> nodes,
        String groupId,
        String excludedEndpoint,
        long timeoutMs
    ) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            for (SofaJraftConsensusEngine node : nodes) {
                if (!node.isStarted()) {
                    continue;
                }
                MetadataCommand probe = probeForGroup(node.router(), groupId);
                String ep = node.leaderEndpoint(probe);
                if (ep != null && !ep.isBlank() && !ep.equals(excludedEndpoint)) {
                    return ep;
                }
            }
            Thread.sleep(100L);
        }
        return null;
    }

    private static boolean hasKey(CompactedMetadataState state, String namespace, String key) {
        return state.captureSnapshot().commands().stream()
            .anyMatch(c -> namespace.equals(c.namespace()) && key.equals(c.key()));
    }

    private static List<Path> findSnapshotFiles(Path root) throws IOException {
        try (Stream<Path> stream = Files.walk(root)) {
            return stream
                .filter(p -> p.getFileName().toString().equals(MetadataSnapshotCodec.SNAPSHOT_FILE_NAME))
                .sorted()
                .collect(Collectors.toList());
        }
    }

    private static void waitUntil(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(100L);
        }
        assertTrue(condition.getAsBoolean(), "condition was not satisfied within " + timeoutMs + "ms");
    }

    private static void waitForPortAvailable(int port, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try (ServerSocket socket = new ServerSocket(port)) {
                socket.setReuseAddress(true);
                return;
            } catch (IOException ignored) {
                Thread.sleep(50L);
            }
        }
    }

    private static List<Integer> allocateDistinctPorts(int count) throws Exception {
        Set<Integer> ports = new HashSet<>();
        while (ports.size() < count) {
            try (ServerSocket socket = new ServerSocket(0)) {
                ports.add(socket.getLocalPort());
            }
        }
        return new ArrayList<>(ports);
    }
}
