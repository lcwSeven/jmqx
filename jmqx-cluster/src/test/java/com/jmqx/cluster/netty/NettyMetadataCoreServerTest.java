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
import com.jmqx.cluster.core.MetadataSnapshot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NettyMetadataCoreServerTest {

    @Test
    void shouldDeliverAllEventsWithoutLostWakeupsUnderRapidApply() throws Exception {
        MetadataCommandGateway noopGateway = new MetadataCommandGateway() {
            @Override
            public long submit(MetadataCommand command) {
                return 0L;
            }
        };
        NettyMetadataCoreServer core = new NettyMetadataCoreServer(
            "127.0.0.1",
            0,
            noopGateway,
            () -> new MetadataSnapshot(0L, List.of()),
            10_000,
            256,
            64,
            5_000
        );
        core.start();

        int total = 200;
        CountDownLatch receivedAll = new CountDownLatch(total);
        Set<Long> seenIndexes = ConcurrentHashMap.newKeySet();
        NettyMetadataReplicantSyncClient replicant = new NettyMetadataReplicantSyncClient(
            "rep-test",
            List.of("127.0.0.1:" + core.boundPort()),
            300,
            16,
            100,
            (logIndex, command) -> {
                if (seenIndexes.add(logIndex)) {
                    receivedAll.countDown();
                }
            },
            () -> {
            }
        );
        replicant.start();
        try {
            // Allow sync client to establish SUBSCRIBE_REQUEST before emitting events.
            Thread.sleep(300L);
            AtomicLong seq = new AtomicLong(0L);
            for (int i = 0; i < total; i++) {
                long idx = seq.incrementAndGet();
                core.apply(idx, new MetadataCommand("route.subscription", "register", "t/" + idx, "", "rep-src"));
            }
            assertTrue(receivedAll.await(5, TimeUnit.SECONDS),
                "expected all " + total + " events delivered, got " + seenIndexes.size());
            assertEquals(total, seenIndexes.size());
        } finally {
            replicant.stop();
            core.stop();
        }
    }

    @Test
    void shouldRebuildReplicantFromSnapshotOnEveryReconnect() throws Exception {
        RecordingGateway gateway = new RecordingGateway();
        // The "old" Core has a long history: its snapshot base is far into its sequence space.
        NettyMetadataCoreServer oldCore = new NettyMetadataCoreServer(
            "127.0.0.1", 0, gateway,
            () -> new MetadataSnapshot(10L, routes("old", 3)),
            10_000, 256, 64, 60_000);
        oldCore.start();
        // The "restarted" Core starts a fresh sequence space: 4 replayed routes, base 4.
        AtomicReference<MetadataSnapshot> newSnapshot = new AtomicReference<>(new MetadataSnapshot(4L, routes("new", 4)));
        NettyMetadataCoreServer newCore = new NettyMetadataCoreServer(
            "127.0.0.1", 0, gateway, newSnapshot::get, 10_000, 256, 64, 60_000);
        newCore.start();

        List<String> applied = new CopyOnWriteArrayList<>();
        AtomicInteger resets = new AtomicInteger();
        NettyMetadataReplicantSyncClient replicant = new NettyMetadataReplicantSyncClient(
            "rep-a",
            List.of("127.0.0.1:" + oldCore.boundPort(), "127.0.0.1:" + newCore.boundPort()),
            300, 16, 100,
            (logIndex, command) -> applied.add(logIndex + ":" + command.key()),
            resets::incrementAndGet);
        replicant.start();
        try {
            assertTrue(waitUntil(() -> applied.size() >= 3, 5_000), "snapshot not received: " + applied);
            assertEquals(1, resets.get());
            // Snapshot entries are numbered so that the last one lands on the base, then the stream continues.
            assertEquals(List.of("8:old/0", "9:old/1", "10:old/2"), applied);

            oldCore.apply(11L, route("old", 3));
            oldCore.apply(12L, route("old", 4));
            assertTrue(waitUntil(() -> applied.size() >= 5, 5_000), "stream not continued: " + applied);

            // The old Core goes away. The replicant carries position 12 from a sequence space the new
            // Core will never reach again soon; resuming from it would starve it forever.
            applied.clear();
            oldCore.stop();
            assertTrue(waitUntil(() -> resets.get() >= 2, 10_000), "no RESET after failover: " + applied);
            assertTrue(waitUntil(() -> applied.size() >= 4, 5_000), "new snapshot not received: " + applied);
            assertEquals(List.of("1:new/0", "2:new/1", "3:new/2", "4:new/3"), applied);

            newCore.apply(5L, route("new", 4));
            newCore.apply(6L, route("new", 5));
            assertTrue(waitUntil(() -> applied.size() >= 6, 5_000), "stream not continued after failover: " + applied);
            assertEquals(List.of("1:new/0", "2:new/1", "3:new/2", "4:new/3", "5:new/4", "6:new/5"), applied);
        } finally {
            replicant.stop();
            oldCore.stop();
            newCore.stop();
        }
    }

    @Test
    void shouldPutTheSnapshotOnTheWireBeforeAnyLiveEvent() throws Exception {
        NettyMetadataCoreServer[] coreHolder = new NettyMetadataCoreServer[1];
        // The supplier applies a fresh event while the snapshot is being built, i.e. after the
        // session exists but (with the fix) before it is registered for pushes.
        NettyMetadataCoreServer core = new NettyMetadataCoreServer(
            "127.0.0.1", 0, new RecordingGateway(),
            () -> {
                coreHolder[0].apply(11L, route("live", 0));
                return new MetadataSnapshot(10L, routes("snap", 2));
            },
            10_000, 256, 64, 60_000);
        coreHolder[0] = core;
        core.start();

        List<String> applied = new CopyOnWriteArrayList<>();
        NettyMetadataReplicantSyncClient replicant = new NettyMetadataReplicantSyncClient(
            "rep-b", List.of("127.0.0.1:" + core.boundPort()), 300, 16, 100,
            (logIndex, command) -> applied.add(logIndex + ":" + command.key()),
            () -> applied.add("RESET"));
        replicant.start();
        try {
            assertTrue(waitUntil(() -> applied.size() >= 4, 5_000), "not delivered: " + applied);
            // RESET, the two snapshot entries, and only then the live event that raced the snapshot.
            assertEquals(List.of("RESET", "9:snap/0", "10:snap/1", "11:live/0"), applied);
        } finally {
            replicant.stop();
            core.stop();
        }
    }

    @Test
    void shouldCleanUpRoutesOnlyWhenTheNodeIsDeclaredDownAndAbortIfItCameBack() throws Exception {
        RecordingGateway gateway = new RecordingGateway();
        List<MetadataCommand> routes = new ArrayList<>();
        routes.addAll(routes("rep-a", 2));
        routes.addAll(routes("rep-b", 1));
        NettyMetadataCoreServer core = new NettyMetadataCoreServer(
            "127.0.0.1", 0, gateway, () -> new MetadataSnapshot(10L, routes), 10_000, 256, 64, 1_000);
        core.start();
        try {
            // A replicant that merely disconnects keeps its routes.
            AtomicInteger resets = new AtomicInteger();
            NettyMetadataReplicantSyncClient replicant = new NettyMetadataReplicantSyncClient(
                "rep-a", List.of("127.0.0.1:" + core.boundPort()), 300, 16, 100, (logIndex, command) -> {
                }, resets::incrementAndGet);
            replicant.start();
            assertTrue(waitUntil(() -> resets.get() >= 1, 5_000), "replicant never synced");
            replicant.stop();
            Thread.sleep(1_600L);
            assertEquals(List.of(), gateway.submitted, "a dropped sync connection must not trigger route cleanup");

            // A node whose lease expired is cleaned up, but only its own routes.
            core.onNodeDown("rep-a");
            assertTrue(waitUntil(() -> gateway.submitted.size() >= 2, 5_000), "cleanup not run: " + gateway.submitted);
            assertEquals(List.of("unregister rep-a/0", "unregister rep-a/1"), format(gateway.submitted));

            // A node that is alive again is left alone.
            gateway.submitted.clear();
            core.setNodeAlivePredicate(nodeId -> true);
            core.onNodeDown("rep-b");
            Thread.sleep(1_600L);
            assertEquals(List.of(), gateway.submitted, "a node that renewed its lease must not be cleaned up");
        } finally {
            core.stop();
        }
    }

    private static List<String> format(List<MetadataCommand> commands) {
        List<String> result = new ArrayList<>();
        for (MetadataCommand command : commands) {
            result.add(command.operation() + " " + command.key());
        }
        return result;
    }

    private static MetadataCommand route(String prefix, int i) {
        return new MetadataCommand("route.subscription", "register", prefix + "/" + i, "", "src");
    }

    private static List<MetadataCommand> routes(String prefix, int count) {
        List<MetadataCommand> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            result.add(new MetadataCommand("route.subscription", "register", prefix + "/" + i, "", prefix));
        }
        return result;
    }

    private static boolean waitUntil(java.util.function.BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(20L);
        }
        return condition.getAsBoolean();
    }

    private static final class RecordingGateway implements MetadataCommandGateway {
        private final List<MetadataCommand> submitted = new CopyOnWriteArrayList<>();

        @Override
        public long submit(MetadataCommand command) {
            submitted.add(command);
            return 1L;
        }
    }
}
