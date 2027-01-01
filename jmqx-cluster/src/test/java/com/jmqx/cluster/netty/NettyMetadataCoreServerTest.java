package com.jmqx.cluster.netty;

import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.cluster.core.MetadataSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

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
}
