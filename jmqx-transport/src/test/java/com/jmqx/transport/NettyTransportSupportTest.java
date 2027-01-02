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

package com.jmqx.transport;

import io.netty.channel.EventLoopGroup;
import io.netty.channel.epoll.EpollServerSocketChannel;
import io.netty.channel.epoll.EpollSocketChannel;
import io.netty.channel.kqueue.KQueueServerSocketChannel;
import io.netty.channel.kqueue.KQueueSocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.channel.uring.IoUringServerSocketChannel;
import io.netty.channel.uring.IoUringSocketChannel;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NettyTransportSupportTest {

    @Test
    void shouldResolveValidTransportAndMatchingChannelClasses() throws Exception {
        NettyTransportSupport.TransportMode mode = NettyTransportSupport.resolveMode();
        assertNotNull(mode);

        switch (mode) {
            case IO_URING -> {
                assertEquals(IoUringServerSocketChannel.class, NettyTransportSupport.serverSocketChannelClass(mode));
                assertEquals(IoUringSocketChannel.class, NettyTransportSupport.socketChannelClass(mode));
            }
            case EPOLL -> {
                assertEquals(EpollServerSocketChannel.class, NettyTransportSupport.serverSocketChannelClass(mode));
                assertEquals(EpollSocketChannel.class, NettyTransportSupport.socketChannelClass(mode));
            }
            case KQUEUE -> {
                assertEquals(KQueueServerSocketChannel.class, NettyTransportSupport.serverSocketChannelClass(mode));
                assertEquals(KQueueSocketChannel.class, NettyTransportSupport.socketChannelClass(mode));
            }
            case NIO -> {
                assertEquals(NioServerSocketChannel.class, NettyTransportSupport.serverSocketChannelClass(mode));
                assertEquals(NioSocketChannel.class, NettyTransportSupport.socketChannelClass(mode));
            }
        }

        EventLoopGroup group = NettyTransportSupport.newEventLoopGroup(mode, 1, "test-io");
        try {
            CompletableFuture<String> executed = new CompletableFuture<>();
            group.next().execute(() -> executed.complete(Thread.currentThread().getName()));
            String threadName = executed.get(5, TimeUnit.SECONDS);
            assertTrue(threadName.startsWith("test-io"), "unexpected thread name: " + threadName);
        } finally {
            group.shutdownGracefully().syncUninterruptibly();
        }
    }

    @Test
    void shouldHonorExplicitNioOverrideProperty() {
        String previous = System.getProperty(NettyTransportSupport.TRANSPORT_TYPE_PROPERTY);
        try {
            System.setProperty(NettyTransportSupport.TRANSPORT_TYPE_PROPERTY, "nio");
            assertEquals(NettyTransportSupport.TransportMode.NIO, NettyTransportSupport.resolveMode());
            assertEquals(NioServerSocketChannel.class, NettyTransportSupport.serverSocketChannelClass());
            assertEquals(NioSocketChannel.class, NettyTransportSupport.socketChannelClass());
        } finally {
            if (previous == null) {
                System.clearProperty(NettyTransportSupport.TRANSPORT_TYPE_PROPERTY);
            } else {
                System.setProperty(NettyTransportSupport.TRANSPORT_TYPE_PROPERTY, previous);
            }
        }
    }

    @Test
    void shouldRunOnJava25WithVirtualThreads() throws Exception {
        assertTrue(Runtime.version().feature() >= 25,
                "Expected Java 25+, got " + Runtime.version());
        CompletableFuture<Boolean> isVirtual = new CompletableFuture<>();
        Thread vt = Thread.ofVirtual().name("jmqx-vt-test").start(() -> isVirtual.complete(Thread.currentThread().isVirtual()));
        vt.join(3_000L);
        assertTrue(isVirtual.get(1, TimeUnit.SECONDS));
    }
}
