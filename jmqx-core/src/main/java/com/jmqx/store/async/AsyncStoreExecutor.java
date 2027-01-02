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

package com.jmqx.store.async;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Asynchronous storage executor.
 * Uses bounded queues with fixed worker threads for storage writes to avoid blocking protocol threads on disk I/O.
 *
 * <p>Writes submitted with a key are routed to the worker that owns that key (hash based), so all writes of
 * one client are executed by a single thread in submission order. Without that affinity a PUBACK's remove
 * could overtake the save it completes (or vice versa) on another worker, resurrecting acknowledged
 * inflight records or dropping them early. Unkeyed tasks are spread round-robin.</p>
 *
 * @author liucaiwen
 * @date 2026/4/13
 */
final class AsyncStoreExecutor implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(AsyncStoreExecutor.class.getName());
    private static final int MAX_DRAIN_BATCH = 256;

    private final List<BlockingQueue<Runnable>> queues;
    private final long enqueueTimeoutMs;
    private final List<Thread> workers;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicInteger roundRobin = new AtomicInteger();
    private final ThreadLocal<List<Runnable>> drainBufferHolder = ThreadLocal.withInitial(
            () -> new ArrayList<>(MAX_DRAIN_BATCH)
    );

    AsyncStoreExecutor(String workerNamePrefix, int queueCapacity, int workerCount, long enqueueTimeoutMs) {
        this.enqueueTimeoutMs = Math.max(0L, enqueueTimeoutMs);
        int normalizedWorkers = Math.max(1, workerCount);
        int capacityPerWorker = Math.max(1024, queueCapacity);
        this.queues = new ArrayList<>(normalizedWorkers);
        this.workers = new ArrayList<>(normalizedWorkers);
        for (int i = 0; i < normalizedWorkers; i++) {
            BlockingQueue<Runnable> queue = new ArrayBlockingQueue<>(capacityPerWorker);
            queues.add(queue);
            Thread worker = new Thread(() -> runLoop(queue), workerNamePrefix + "-" + i);
            worker.setDaemon(true);
            worker.start();
            workers.add(worker);
        }
    }

    /** Submits a task without affinity; it is spread round-robin over the workers. */
    boolean submit(Runnable runnable) {
        if (queues.size() == 1) {
            return submitTo(queues.get(0), runnable);
        }
        int strip = Math.floorMod(roundRobin.getAndIncrement(), queues.size());
        return submitTo(queues.get(strip), runnable);
    }

    /**
     * Submits a task bound to {@code key}: every task with the same key runs on the same worker, in
     * submission order. Returns false only when the queue is full (or the executor is closed).
     */
    boolean submit(String key, Runnable runnable) {
        if (key == null || queues.size() == 1) {
            return submit(runnable);
        }
        int strip = Math.floorMod(key.hashCode(), queues.size());
        return submitTo(queues.get(strip), runnable);
    }

    private boolean submitTo(BlockingQueue<Runnable> queue, Runnable runnable) {
        if (runnable == null || !running.get()) {
            return false;
        }
        try {
            if (enqueueTimeoutMs == 0L) {
                return queue.offer(runnable);
            }
            return queue.offer(runnable, enqueueTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Returns true once {@link #close()} has started. Callers must not fall back to running the task
     * synchronously in that state: the owning RocksDB engine is released right after the executor.
     */
    boolean isClosed() {
        return !running.get();
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        for (Thread worker : workers) {
            worker.interrupt();
        }
        for (Thread worker : workers) {
            try {
                worker.join(1000L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        // Drain every queue in order so that keyed writes keep their relative order.
        for (BlockingQueue<Runnable> queue : queues) {
            Runnable task;
            while ((task = queue.poll()) != null) {
                runTask(task);
            }
        }
    }

    private void runLoop(BlockingQueue<Runnable> queue) {
        while (running.get()) {
            try {
                Runnable task = queue.poll(500, TimeUnit.MILLISECONDS);
                if (task == null) {
                    continue;
                }
                runTask(task);
                List<Runnable> drainBuffer = drainBufferHolder.get();
                drainBuffer.clear();
                queue.drainTo(drainBuffer, MAX_DRAIN_BATCH);
                for (Runnable drainedTask : drainBuffer) {
                    runTask(drainedTask);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private static void runTask(Runnable task) {
        try {
            task.run();
        } catch (Exception exception) {
            LOG.warning("[STORE][ASYNC] task failed, error=" + exception.getMessage());
        }
    }
}
