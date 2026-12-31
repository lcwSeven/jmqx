package com.jmqx.cluster.netty;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NettyClusterMessageTransportTest {

    @Test
    void shouldDeliverZeroCopyTlvMessagesWithStripedConnectionsAndDynamicEndpointUpdate() throws Exception {
        NettyClusterMessageTransport node1 = new NettyClusterMessageTransport("node-1", "127.0.0.1", 0, 2000, Map.of(), 4);
        NettyClusterMessageTransport node2 = new NettyClusterMessageTransport("node-2", "127.0.0.1", 0, 2000, Map.of(), 4);

        List<String> orderedPayloads = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(20);
        CountDownLatch sharedLatch = new CountDownLatch(1);
        List<Set<String>> receivedSharedGroups = new CopyOnWriteArrayList<>();

        node2.setMessageConsumer((topic, payload, qos, includeNormal, sharedGroups) -> {
            String body = new String(payload, StandardCharsets.UTF_8);
            if ("ordered/topic".equals(topic)) {
                orderedPayloads.add(body);
                latch.countDown();
            } else if ("shared/topic".equals(topic) && !includeNormal && sharedGroups != null) {
                receivedSharedGroups.add(sharedGroups);
                sharedLatch.countDown();
            }
        });

        node1.start();
        node2.start();
        try {
            // Dynamically register node-2 endpoint (no static config needed)
            node1.updateNodeEndpoint("node-2", "127.0.0.1:" + node2.boundPort());

            for (int i = 0; i < 20; i++) {
                node1.dispatch("ordered/topic", ("msg-" + i).getBytes(StandardCharsets.UTF_8), 1, "node-2", true, null);
            }
            assertTrue(latch.await(5, TimeUnit.SECONDS));
            assertEquals(20, orderedPayloads.size());
            // Per-topic striping guarantees strict FIFO ordering
            for (int i = 0; i < 20; i++) {
                assertEquals("msg-" + i, orderedPayloads.get(i));
            }

            node1.dispatch("shared/topic", "hi".getBytes(StandardCharsets.UTF_8), 2, "node-2", false, Set.of("g2", "g1"));
            assertTrue(sharedLatch.await(5, TimeUnit.SECONDS));
            assertEquals(Set.of("g1", "g2"), receivedSharedGroups.get(0));
        } finally {
            node1.stop();
            node2.stop();
        }
    }
}
