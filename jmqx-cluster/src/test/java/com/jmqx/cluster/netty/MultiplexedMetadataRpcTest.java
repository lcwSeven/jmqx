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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiplexedMetadataRpcTest {

    @Test
    void shouldMultiplexConcurrentSingleAndBatchRequestsOverSingleConnection() throws Exception {
        AtomicLong seq = new AtomicLong(1L);
        AtomicInteger batchCalls = new AtomicInteger(0);
        MetadataCommandGateway serverGateway = new MetadataCommandGateway() {
            @Override
            public long submit(MetadataCommand command) {
                return seq.getAndIncrement();
            }

            @Override
            public long submitBatch(List<MetadataCommand> commands) {
                batchCalls.incrementAndGet();
                return seq.addAndGet(commands.size());
            }
        };

        NettyMetadataCoreServer server = new NettyMetadataCoreServer(
            "127.0.0.1", 0, serverGateway, () -> new MetadataSnapshot(0L, List.of()), 10_000, 1024, 128, 5000
        );
        server.start();
        NettyMetadataCommandGateway client = new NettyMetadataCommandGateway(
            List.of("127.0.0.1:" + server.boundPort()), 3000
        );
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            int total = 150;
            List<CompletableFuture<Long>> futures = new ArrayList<>(total);
            for (int i = 0; i < total; i++) {
                int idx = i;
                futures.add(CompletableFuture.supplyAsync(() -> {
                    MetadataCommand cmd = new MetadataCommand("route.subscription", "register", "t/" + idx, null, "n1");
                    return client.submit(cmd);
                }, pool));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);
            for (CompletableFuture<Long> f : futures) {
                assertTrue(f.get() > 0L);
            }

            long batchIdx = client.submitBatch(List.of(
                new MetadataCommand("route.subscription", "register", "b/1", null, "n1"),
                new MetadataCommand("route.subscription", "register", "b/2", null, "n1"),
                new MetadataCommand("route.subscription", "register", "b/3", null, "n1")
            ));
            assertTrue(batchIdx >= total + 3);
            assertEquals(1, batchCalls.get());
        } finally {
            client.close();
            server.stop();
        }
    }

    @Test
    void shouldRedirectFromFollowerToLeader() {
        AtomicLong seq = new AtomicLong(10L);
        NettyMetadataCoreServer leader = new NettyMetadataCoreServer(
            "127.0.0.1", 0,
            command -> seq.incrementAndGet(),
            () -> new MetadataSnapshot(0L, List.of()),
            1000, 128, 64, 5000
        );
        leader.start();
        String leaderEndpoint = "127.0.0.1:" + leader.boundPort();

        MetadataCommandGateway followerGateway = new MetadataCommandGateway() {
            @Override
            public long submit(MetadataCommand command) {
                return -1L;
            }

            @Override
            public String leaderEndpoint(MetadataCommand command) {
                return leaderEndpoint;
            }
        };
        NettyMetadataCoreServer follower = new NettyMetadataCoreServer(
            "127.0.0.1", 0,
            followerGateway,
            () -> new MetadataSnapshot(0L, List.of()),
            1000, 128, 64, 5000
        );
        follower.start();
        NettyMetadataCommandGateway client = new NettyMetadataCommandGateway(
            List.of("127.0.0.1:" + follower.boundPort()), 3000
        );
        try {
            long committed = client.submit(new MetadataCommand("session.client", "online", "c1", "1", "n2"));
            assertTrue(committed > 10L);
        } finally {
            client.close();
            follower.stop();
            leader.stop();
        }
    }
}
