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
import io.netty.channel.IoHandlerFactory;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.epoll.Epoll;
import io.netty.channel.epoll.EpollIoHandler;
import io.netty.channel.epoll.EpollServerSocketChannel;
import io.netty.channel.epoll.EpollSocketChannel;
import io.netty.channel.kqueue.KQueue;
import io.netty.channel.kqueue.KQueueIoHandler;
import io.netty.channel.kqueue.KQueueServerSocketChannel;
import io.netty.channel.kqueue.KQueueSocketChannel;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.ServerSocketChannel;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.channel.uring.IoUring;
import io.netty.channel.uring.IoUringIoHandler;
import io.netty.channel.uring.IoUringServerSocketChannel;
import io.netty.channel.uring.IoUringSocketChannel;
import io.netty.util.concurrent.DefaultThreadFactory;

import java.util.Locale;

/**
 * Netty 4.2 native transport factory using {@link MultiThreadIoEventLoopGroup}
 * and {@link IoHandlerFactory}.
 *
 * <p>Default selection priority: {@code io_uring} -> {@code epoll} -> {@code kqueue} -> {@code nio}.
 * Can be explicitly overridden with JVM system property
 * {@code -Djmqx.transport.type=auto|io_uring|epoll|kqueue|nio}.</p>
 */
public final class NettyTransportSupport {
    public static final String TRANSPORT_TYPE_PROPERTY = "jmqx.transport.type";

    private NettyTransportSupport() {
    }

    public enum TransportMode {
        IO_URING,
        EPOLL,
        KQUEUE,
        NIO
    }

    public static TransportMode resolveMode() {
        String configured = System.getProperty(TRANSPORT_TYPE_PROPERTY, "auto");
        String normalized = configured == null ? "auto" : configured.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "io_uring", "iouring", "uring" -> isIoUringAvailable() ? TransportMode.IO_URING : TransportMode.NIO;
            case "epoll" -> isEpollAvailable() ? TransportMode.EPOLL : TransportMode.NIO;
            case "kqueue" -> isKQueueAvailable() ? TransportMode.KQUEUE : TransportMode.NIO;
            case "nio" -> TransportMode.NIO;
            default -> autoDetectMode();
        };
    }

    public static EventLoopGroup newEventLoopGroup(int threads, String threadPrefix) {
        return newEventLoopGroup(resolveMode(), threads, threadPrefix);
    }

    public static EventLoopGroup newEventLoopGroup(TransportMode mode, int threads, String threadPrefix) {
        int normalizedThreads = Math.max(threads, 0);
        String prefix = (threadPrefix == null || threadPrefix.isBlank()) ? "jmqx-io" : threadPrefix;
        DefaultThreadFactory threadFactory = new DefaultThreadFactory(prefix, true);
        return new MultiThreadIoEventLoopGroup(normalizedThreads, threadFactory, newIoHandlerFactory(mode));
    }

    public static Class<? extends ServerSocketChannel> serverSocketChannelClass() {
        return serverSocketChannelClass(resolveMode());
    }

    public static Class<? extends ServerSocketChannel> serverSocketChannelClass(TransportMode mode) {
        return switch (mode) {
            case IO_URING -> IoUringServerSocketChannel.class;
            case EPOLL -> EpollServerSocketChannel.class;
            case KQUEUE -> KQueueServerSocketChannel.class;
            case NIO -> NioServerSocketChannel.class;
        };
    }

    public static Class<? extends SocketChannel> socketChannelClass() {
        return socketChannelClass(resolveMode());
    }

    public static Class<? extends SocketChannel> socketChannelClass(TransportMode mode) {
        return switch (mode) {
            case IO_URING -> IoUringSocketChannel.class;
            case EPOLL -> EpollSocketChannel.class;
            case KQUEUE -> KQueueSocketChannel.class;
            case NIO -> NioSocketChannel.class;
        };
    }

    private static IoHandlerFactory newIoHandlerFactory(TransportMode mode) {
        return switch (mode) {
            case IO_URING -> IoUringIoHandler.newFactory();
            case EPOLL -> EpollIoHandler.newFactory();
            case KQUEUE -> KQueueIoHandler.newFactory();
            case NIO -> NioIoHandler.newFactory();
        };
    }

    private static TransportMode autoDetectMode() {
        if (isIoUringAvailable()) {
            return TransportMode.IO_URING;
        }
        if (isEpollAvailable()) {
            return TransportMode.EPOLL;
        }
        if (isKQueueAvailable()) {
            return TransportMode.KQUEUE;
        }
        return TransportMode.NIO;
    }

    private static boolean isIoUringAvailable() {
        try {
            return IoUring.isAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isEpollAvailable() {
        try {
            return Epoll.isAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isKQueueAvailable() {
        try {
            return KQueue.isAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
