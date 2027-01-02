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

import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SofaJraftClusterFailoverTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldElectLeaderReplicateFailOverAndReplayLogsOnRestart() throws Exception {
        List<Integer> ports = allocateDistinctPorts(3);
        List<String> serverIds = ports.stream().map(p -> "127.0.0.1:" + p).toList();
        String initialConf = String.join(",", serverIds);

        List<SofaJraftConsensusEngine> engines = new ArrayList<>();
        List<List<MetadataCommand>> appliedLogs = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            List<MetadataCommand> log = new CopyOnWriteArrayList<>();
            SofaJraftConsensusEngine engine = newEngine(serverIds.get(i), initialConf, tempDir.resolve("node-" + i));
            engine.registerApplier((seq, cmd) -> log.add(cmd));
            engines.add(engine);
            appliedLogs.add(log);
        }

        SofaJraftConsensusEngine restarted = null;
        try {
            engines.forEach(SofaJraftConsensusEngine::start);
            for (SofaJraftConsensusEngine engine : engines) {
                assertTrue(engine.isStarted());
                assertEquals(List.of("jmqx-failover-it"), engine.groupIds());
            }

            // Phase 1: wait for leader election and replicate single + batch commands.
            String leaderEndpoint = waitForLeaderEndpoint(engines, null, 30_000L);
            assertNotNull(leaderEndpoint);
            int leaderIdx = serverIds.indexOf(leaderEndpoint);
            assertTrue(leaderIdx >= 0, "unexpected leader endpoint: " + leaderEndpoint);
            SofaJraftConsensusEngine leader = engines.get(leaderIdx);

            MetadataCommand cmd1 = new MetadataCommand(
                ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "sensors/+/temp", null, "node-0"
            );
            MetadataCommand cmd2 = new MetadataCommand(
                ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "client-a", "1000", "node-1"
            );
            MetadataCommand cmd3 = new MetadataCommand(
                ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "sensors/1/temp", "1|0|MjU=", "node-2"
            );

            assertTrue(leader.submit(cmd1) > 0L);
            assertTrue(leader.submitBatch(List.of(cmd2, cmd3)) > 0L);

            for (List<MetadataCommand> log : appliedLogs) {
                waitUntil(() -> containsKey(log, "sensors/+/temp")
                    && containsKey(log, "client-a")
                    && containsKey(log, "sensors/1/temp"), 15_000L);
            }

            // Phase 2: stop the leader, wait for a new leader among survivors, and replicate a new command.
            leader.stop();
            List<SofaJraftConsensusEngine> survivors = new ArrayList<>();
            List<List<MetadataCommand>> survivorLogs = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                if (i != leaderIdx) {
                    survivors.add(engines.get(i));
                    survivorLogs.add(appliedLogs.get(i));
                }
            }

            String newLeaderEndpoint = waitForLeaderEndpoint(survivors, leaderEndpoint, 30_000L);
            assertNotNull(newLeaderEndpoint);
            assertNotEquals(leaderEndpoint, newLeaderEndpoint);
            SofaJraftConsensusEngine newLeader = engines.get(serverIds.indexOf(newLeaderEndpoint));

            MetadataCommand afterFailover = new MetadataCommand(
                ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "after/failover", null, "survivor"
            );
            assertTrue(newLeader.submit(afterFailover) > 0L);

            for (List<MetadataCommand> log : survivorLogs) {
                waitUntil(() -> containsKey(log, "after/failover"), 15_000L);
            }

            // Phase 3: restart the old leader against its original data directory and verify full log replay + catch-up.
            List<MetadataCommand> restartedLog = new CopyOnWriteArrayList<>();
            restarted = newEngine(serverIds.get(leaderIdx), initialConf, tempDir.resolve("node-" + leaderIdx));
            restarted.registerApplier((seq, cmd) -> restartedLog.add(cmd));
            restarted.start();

            waitUntil(() -> containsKey(restartedLog, "sensors/+/temp")
                && containsKey(restartedLog, "client-a")
                && containsKey(restartedLog, "sensors/1/temp")
                && containsKey(restartedLog, "after/failover"), 30_000L);
        } finally {
            if (restarted != null) {
                restarted.stop();
            }
            for (SofaJraftConsensusEngine engine : engines) {
                engine.stop();
            }
        }
    }

    private static SofaJraftConsensusEngine newEngine(String serverId, String initialConf, Path dataDir) {
        return new SofaJraftConsensusEngine(
            "jmqx-failover-it",
            serverId,
            initialConf,
            dataDir.toString(),
            0,
            0,
            800,
            0,
            5_000
        );
    }

    private static String waitForLeaderEndpoint(
        List<SofaJraftConsensusEngine> nodes,
        String excludedEndpoint,
        long timeoutMs
    ) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            for (SofaJraftConsensusEngine node : nodes) {
                String endpoint = node.leaderEndpoint(null);
                if (endpoint != null && !endpoint.isBlank() && !endpoint.equals(excludedEndpoint)) {
                    return endpoint;
                }
            }
            Thread.sleep(100L);
        }
        return null;
    }

    private static boolean containsKey(List<MetadataCommand> log, String key) {
        for (MetadataCommand cmd : log) {
            if (cmd != null && key.equals(cmd.key())) {
                return true;
            }
        }
        return false;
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
