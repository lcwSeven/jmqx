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

package com.jmqx.bridge;

import org.jetbrains.annotations.NotNull;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Asynchronous message bridge backed by a bounded queue and a fixed thread pool.
 * Producer threads only enqueue quickly; multiple workers perform the actual bridge dispatch in parallel.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public class AsyncMessageBridge implements MessageBridge {
    private static final Logger LOG = Logger.getLogger(AsyncMessageBridge.class.getName());
    private static final int MIN_QUEUE_CAPACITY = 1024;
    private static final int MIN_WORKER_COUNT = 1;
    private static final int SHUTDOWN_WAIT_SECONDS = 5;

    private final MessageBridge delegate;
    private final ThreadPoolExecutor executor;
    private final AtomicBoolean running = new AtomicBoolean(true);

    public AsyncMessageBridge(MessageBridge delegate, int queueCapacity, int workerCount) {
        this.delegate = delegate;
        int normalizedQueueCapacity = normalizeQueueCapacity(queueCapacity);
        int normalizedWorkerCount = normalizeWorkerCount(workerCount);
        ThreadFactory threadFactory = new BridgeThreadFactory();
        this.executor = new ThreadPoolExecutor(
                normalizedWorkerCount,
                normalizedWorkerCount,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(normalizedQueueCapacity),
                threadFactory
        );
    }

    @Override
    public void publish(BridgeMessage message) {
        if (!running.get() || message == null) {
            return;
        }
        try {
            executor.execute(new PublishTask(delegate, message));
        } catch (RejectedExecutionException exception) {
            LOG.warning("[BRIDGE] async queue is full, drop message topic=" + message.topic());
        }
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
                LOG.warning("[BRIDGE] async workers shutdown timeout, force stop");
                executor.shutdownNow();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
        delegate.close();
    }

    private static int normalizeQueueCapacity(int queueCapacity) {
        return Math.max(queueCapacity, MIN_QUEUE_CAPACITY);
    }

    private static int normalizeWorkerCount(int workerCount) {
        return Math.max(workerCount, MIN_WORKER_COUNT);
    }

    private static class BridgeThreadFactory implements ThreadFactory {
        private final AtomicInteger workerIndex = new AtomicInteger(0);

        @Override
        public Thread newThread(@NotNull Runnable runnable) {
            Thread thread = new Thread(runnable, "jmqx-bridge-worker-" + workerIndex.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }

    private record PublishTask(MessageBridge delegate, BridgeMessage message) implements Runnable {

        @Override
        public void run() {
            try {
                delegate.publish(message);
            } catch (Exception exception) {
                LOG.warning("[BRIDGE] async publish failed: " + exception.getMessage());
            }
        }
    }
}
