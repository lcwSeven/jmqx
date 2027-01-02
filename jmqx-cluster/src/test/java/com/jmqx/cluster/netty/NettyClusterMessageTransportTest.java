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

import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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

    @Test
    void shouldHoldBackFramesForAPeerThatStopsReadingAndDropOnlyOnceTheStripeQueueIsFull() throws Exception {
        long droppedBefore = NettyClusterMessageTransport.framesDroppedSlowPeerTotal();
        CountDownLatch startReading = new CountDownLatch(1);
        AtomicInteger framesReceived = new AtomicInteger();
        // A peer that accepts the connection but reads nothing until told to, so the transport's socket
        // buffer fills up and the channel stops being writable.
        try (ServerSocket slowPeer = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            slowPeer.setReceiveBufferSize(16 * 1024);
            Thread peer = new Thread(() -> {
                try (Socket accepted = slowPeer.accept()) {
                    awaitRelease(startReading);
                    countFrames(accepted, framesReceived);
                } catch (IOException ignored) {
                    // transport closed the connection
                }
            }, "slow-peer");
            peer.setDaemon(true);
            peer.start();

            NettyClusterMessageTransport node = new NettyClusterMessageTransport("node-1", "127.0.0.1", 0, 2000, Map.of(), 1);
            node.start();
            try {
                node.updateNodeEndpoint("slow", "127.0.0.1:" + slowPeer.getLocalPort());
                byte[] payload = new byte[1024];
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                int dispatched = 0;
                while (NettyClusterMessageTransport.framesDroppedSlowPeerTotal() == droppedBefore) {
                    assertTrue(System.nanoTime() < deadline,
                        "frames were never dropped for the peer that stopped reading after " + dispatched + " dispatches");
                    node.dispatch("slow/topic", payload, 0, "slow", true, null);
                    dispatched++;
                }
                // Only the frame that found the stripe queue full is dropped; everything else stays queued.
                assertEquals(droppedBefore + 1, NettyClusterMessageTransport.framesDroppedSlowPeerTotal());
                assertEquals(0, framesReceived.get());

                // Once the peer drains, the held-back frames follow in full and exactly once.
                startReading.countDown();
                long deliveryDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                while (framesReceived.get() < dispatched - 1) {
                    assertTrue(System.nanoTime() < deliveryDeadline,
                        "held-back frames did not resume: received=" + framesReceived.get() + " of " + (dispatched - 1));
                    Thread.sleep(20L);
                }
                node.stop();
                peer.join(TimeUnit.SECONDS.toMillis(5));
                assertEquals(dispatched - 1, framesReceived.get());
            } finally {
                startReading.countDown();
                node.stop();
            }
        }
    }

    private static void awaitRelease(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Counts length-prefixed frames until the transport closes the connection. */
    private static void countFrames(Socket socket, AtomicInteger counter) throws IOException {
        DataInputStream in = new DataInputStream(socket.getInputStream());
        try {
            while (true) {
                int length = in.readInt();
                in.readFully(new byte[length]);
                counter.incrementAndGet();
            }
        } catch (EOFException endOfStream) {
            // connection closed by the transport
        }
    }
}
