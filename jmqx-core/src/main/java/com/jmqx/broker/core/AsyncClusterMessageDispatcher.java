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

package com.jmqx.broker.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Asynchronous cluster message dispatcher.
 * Uses a bounded queue and worker threads to isolate network jitter from the main MQTT path.
 *
 * @author liucaiwen
 * @date 2026/4/13
 */
public class AsyncClusterMessageDispatcher implements ClusterMessageDispatcher, AutoCloseable {
    private static final Logger LOG = Logger.getLogger(AsyncClusterMessageDispatcher.class.getName());

    private final ClusterMessageDispatcher delegate;
    private final BlockingQueue<DispatchTask> queue;
    private final long enqueueTimeoutMs;
    private final Thread[] workers;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicLong dispatchedCount = new AtomicLong(0);
    private final AtomicLong droppedCount = new AtomicLong(0);
    private final AtomicLong lastDropLogAtMs = new AtomicLong(0);

    public long dispatchedCount() {
        return dispatchedCount.get();
    }

    public long droppedCount() {
        return droppedCount.get();
    }

    public int queueSize() {
        return queue.size();
    }

    public AsyncClusterMessageDispatcher(
            ClusterMessageDispatcher delegate,
            int queueCapacity,
            int workerCount,
            long enqueueTimeoutMs
    ) {
        this.delegate = delegate == null ? (topic, payload, publishQos, targetPlans) -> {
        } : delegate;
        this.queue = new ArrayBlockingQueue<>(Math.max(1_024, queueCapacity));
        this.enqueueTimeoutMs = Math.max(0L, enqueueTimeoutMs);
        int normalizedWorkerCount = Math.max(1, workerCount);
        this.workers = new Thread[normalizedWorkerCount];
        for (int i = 0; i < normalizedWorkerCount; i++) {
            int index = i;
            Thread worker = new Thread(() -> runWorker(index), "jmqx-cluster-dispatch-" + index);
            worker.setDaemon(true);
            worker.start();
            workers[i] = worker;
        }
    }

    @Override
    public void dispatch(String topic, byte[] payload, int publishQos, Map<String, DispatchTarget> targetPlans) {
        if (!running.get() || topic == null || topic.isBlank() || payload == null || targetPlans == null || targetPlans.isEmpty()) {
            return;
        }
        DispatchTask task = new DispatchTask(topic, payload, publishQos, copyTargetPlans(targetPlans));
        boolean offered;
        try {
            offered = enqueueTimeoutMs == 0
                    ? queue.offer(task)
                    : queue.offer(task, enqueueTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return;
        }
        if (offered) {
            return;
        }
        long dropped = droppedCount.incrementAndGet();
        logDropIfDue(dropped, topic);
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        for (Thread worker : workers) {
            if (worker != null) {
                worker.interrupt();
            }
        }
        for (Thread worker : workers) {
            if (worker == null) {
                continue;
            }
            try {
                worker.join(1000L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        queue.clear();
    }

    /**
     * Runs a worker thread.
     *
     * @param index worker thread index
     */
    private void runWorker(int index) {
        List<DispatchTask> batch = new ArrayList<>(256);
        while (running.get()) {
            try {
                // Block for the first task, then drain a batch to cut lock contention
                DispatchTask first = queue.poll(500, TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                batch.clear();
                batch.add(first);
                queue.drainTo(batch, 255);
                for (DispatchTask task : batch) {
                    try {
                        delegate.dispatch(task.topic(), task.payload(), task.publishQos(), task.targetPlans());
                        dispatchedCount.incrementAndGet();
                    } catch (Exception exception) {
                        LOG.warning("[CLUSTER][ASYNC_DISPATCH] worker failed index=" + index + ", error=" + exception.getMessage());
                    }
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * Copies the target dispatch plans.
     *
     * @param targetPlans target dispatch plans
     * @return copied target dispatch plans
     */
    private Map<String, DispatchTarget> copyTargetPlans(Map<String, DispatchTarget> targetPlans) {
        Map<String, DispatchTarget> copied = new HashMap<>(targetPlans.size());
        targetPlans.forEach((nodeId, target) -> {
            if (nodeId == null || nodeId.isBlank() || target == null) {
                return;
            }
            copied.put(nodeId, target);
        });
        return copied;
    }

    /**
     * Logs dropped messages at a rate-limited interval.
     *
     * @param dropped total dropped message count
     * @param topic   topic of the dropped message
     */
    private void logDropIfDue(long dropped, String topic) {
        long now = System.currentTimeMillis();
        long last = lastDropLogAtMs.get();
        if (now - last < 1000) {
            return;
        }
        if (!lastDropLogAtMs.compareAndSet(last, now)) {
            return;
        }
        // Log dropped message warning
        LOG.warning(() -> "[CLUSTER][ASYNC_DISPATCH] queue full, drop message"
                + ", droppedTotal=" + dropped + ", queueSize=" + queue.size() + ", topic=" + topic);
    }

    private record DispatchTask(
            String topic,
            byte[] payload,
            int publishQos,
            Map<String, DispatchTarget> targetPlans
    ) {
    }
}
