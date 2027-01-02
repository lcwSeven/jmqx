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

import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Dedicated asynchronous submitter for cluster metadata commands.
 *
 * <p>Protocol threads only enqueue coalesced command keys into memory and return
 * immediately without waiting on Raft or cluster RPCs. Dedicated worker threads
 * submit commands concurrently across distinct keys while serializing updates
 * per coalesce key so newer state always supersedes stale pending mutations.</p>
 */
public class AsyncMetadataCommandSubmitter implements AutoCloseable {
    public static final int DEFAULT_WORKER_COUNT = 2;
    public static final int DEFAULT_QUEUE_CAPACITY = 65_536;
    public static final long DEFAULT_RETRY_INTERVAL_MS = 2_000L;
    public static final int MAX_BATCH_SIZE = 64;

    private static final String SUBSCRIPTION_NAMESPACE = "route.subscription";
    private static final String RETAINED_NAMESPACE = "retained.message";
    private static final long POLL_TIMEOUT_MS = 200L;
    private static final long LOG_THROTTLE_INTERVAL_MS = 1_000L;
    private static final long WORKER_JOIN_TIMEOUT_MS = 2_000L;

    private final MetadataCommandGateway metadataCommandGateway;
    private final Logger logger;
    private final long retryIntervalMs;
    private final int maxPendingKeys;
    private final BlockingQueue<String> readyQueue;
    private final ConcurrentMap<String, KeySlot> slots = new ConcurrentHashMap<>();
    private final Thread[] workers;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicLong submittedCount = new AtomicLong(0L);
    private final AtomicLong failedCount = new AtomicLong(0L);
    private final AtomicLong droppedCount = new AtomicLong(0L);
    private final AtomicLong lastWarnLogAtMs = new AtomicLong(0L);

    public AsyncMetadataCommandSubmitter(MetadataCommandGateway metadataCommandGateway, Logger logger) {
        this(
            metadataCommandGateway,
            DEFAULT_WORKER_COUNT,
            DEFAULT_QUEUE_CAPACITY,
            DEFAULT_RETRY_INTERVAL_MS,
            logger
        );
    }

    public AsyncMetadataCommandSubmitter(
        MetadataCommandGateway metadataCommandGateway,
        int workerCount,
        int queueCapacity,
        long retryIntervalMs,
        Logger logger
    ) {
        this.metadataCommandGateway = Objects.requireNonNull(metadataCommandGateway, "metadataCommandGateway");
        this.logger = logger == null ? Logger.getLogger(AsyncMetadataCommandSubmitter.class.getName()) : logger;
        int normalizedWorkers = Math.max(1, workerCount);
        int normalizedQueueCapacity = Math.max(1_024, queueCapacity);
        this.retryIntervalMs = Math.max(100L, retryIntervalMs);
        this.maxPendingKeys = Math.max(normalizedQueueCapacity * 2, 131_072);
        this.readyQueue = new ArrayBlockingQueue<>(normalizedQueueCapacity);
        this.workers = new Thread[normalizedWorkers];
        for (int i = 0; i < normalizedWorkers; i++) {
            int index = i;
            Thread worker = new Thread(() -> runWorker(index), "jmqx-metadata-submitter-" + index);
            worker.setDaemon(true);
            worker.start();
            this.workers[i] = worker;
        }
    }

    /**
     * Enqueues a metadata command asynchronously without blocking the caller thread.
     */
    public void submitAsync(MetadataCommand command, String context) {
        if (!running.get() || command == null) {
            return;
        }
        String key = metadataCoalesceKey(command);
        if (!slots.containsKey(key) && slots.size() >= maxPendingKeys) {
            long dropped = droppedCount.incrementAndGet();
            logThrottledWarning(() -> "[CLUSTER] metadata pending map reached capacity, drop command"
                + ", context=" + context + ", droppedTotal=" + dropped + ", pendingKeys=" + slots.size());
            return;
        }
        boolean[] shouldEnqueue = {false};
        slots.compute(key, (ignored, slot) -> {
            if (slot == null) {
                slot = new KeySlot();
            }
            slot.latestCommand = command;
            slot.latestContext = context;
            slot.generation++;
            slot.attempts = 0;
            slot.nextRetryAtMs = 0L;
            if (!slot.inFlight && !slot.queued) {
                slot.queued = true;
                shouldEnqueue[0] = true;
            }
            return slot;
        });
        if (shouldEnqueue[0]) {
            enqueueKey(key, context);
        }
    }

    /**
     * Non-blocking scan that re-enqueues failed commands whose retry backoff has elapsed.
     */
    public int triggerDueRetries() {
        if (!running.get() || slots.isEmpty()) {
            return 0;
        }
        long now = System.currentTimeMillis();
        int enqueued = 0;
        for (String key : slots.keySet()) {
            if (!running.get()) {
                break;
            }
            boolean[] shouldEnqueue = {false};
            slots.computeIfPresent(key, (ignored, slot) -> {
                if (!slot.inFlight && !slot.queued && slot.latestCommand != null && slot.nextRetryAtMs <= now) {
                    slot.queued = true;
                    shouldEnqueue[0] = true;
                }
                return slot;
            });
            if (!shouldEnqueue[0]) {
                continue;
            }
            if (!readyQueue.offer(key)) {
                slots.computeIfPresent(key, (ignored, slot) -> {
                    slot.queued = false;
                    return slot;
                });
                break;
            }
            enqueued++;
        }
        return enqueued;
    }

    public int pendingKeyCount() {
        return slots.size();
    }

    public long submittedCount() {
        return submittedCount.get();
    }

    public long failedCount() {
        return failedCount.get();
    }

    public long droppedCount() {
        return droppedCount.get();
    }

    public void shutdown() {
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
                worker.join(WORKER_JOIN_TIMEOUT_MS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        readyQueue.clear();
        slots.clear();
    }

    @Override
    public void close() {
        shutdown();
    }

    /**
     * Builds the coalescing key for one metadata command.
     *
     * <p>Subscription and retained commands coalesce across operations so the latest
     * state wins; session commands keep distinct keys per operation so online and
     * auth-cache-evict events do not overwrite each other.</p>
     */
    static String metadataCoalesceKey(MetadataCommand command) {
        if (command == null) {
            return "";
        }
        String namespace = Objects.toString(command.namespace(), "");
        String key = Objects.toString(command.key(), "");
        String sourceNodeId = Objects.toString(command.sourceNodeId(), "");
        StringBuilder builder = new StringBuilder(128);
        builder.append(namespace).append('|');
        if (RETAINED_NAMESPACE.equals(namespace)) {
            builder.append(key);
            return builder.toString();
        }
        if (SUBSCRIPTION_NAMESPACE.equals(namespace)) {
            builder.append(key).append('|')
                .append(sourceNodeId).append('|')
                .append(Objects.toString(command.value(), ""));
            return builder.toString();
        }
        builder.append(Objects.toString(command.operation(), "")).append('|')
            .append(key).append('|')
            .append(sourceNodeId);
        return builder.toString();
    }

    private void runWorker(int workerIndex) {
        List<String> batchKeys = new ArrayList<>(MAX_BATCH_SIZE);
        while (running.get()) {
            try {
                batchKeys.clear();
                String firstKey = readyQueue.poll(POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                if (firstKey == null) {
                    continue;
                }
                batchKeys.add(firstKey);
                readyQueue.drainTo(batchKeys, MAX_BATCH_SIZE - 1);
                processBatch(batchKeys);
            } catch (InterruptedException exception) {
                if (!running.get()) {
                    Thread.currentThread().interrupt();
                    break;
                }
            } catch (Throwable throwable) {
                logThrottledWarning(() -> "[CLUSTER] metadata worker error index=" + workerIndex
                    + ", error=" + throwable.getMessage());
            }
        }
    }

    private void processBatch(List<String> keys) {
        long now = System.currentTimeMillis();
        List<ClaimedEntry> claimed = new ArrayList<>(keys.size());
        for (String key : keys) {
            MetadataCommand[] commandHolder = new MetadataCommand[1];
            String[] contextHolder = new String[1];
            long[] generationHolder = new long[1];
            slots.computeIfPresent(key, (ignored, slot) -> {
                slot.queued = false;
                if (slot.inFlight || slot.latestCommand == null) {
                    return slot;
                }
                if (slot.nextRetryAtMs > now) {
                    return slot;
                }
                slot.inFlight = true;
                commandHolder[0] = slot.latestCommand;
                contextHolder[0] = slot.latestContext;
                generationHolder[0] = slot.generation;
                return slot;
            });
            if (commandHolder[0] != null) {
                claimed.add(new ClaimedEntry(key, commandHolder[0], contextHolder[0], generationHolder[0]));
            }
        }
        if (claimed.isEmpty()) {
            return;
        }
        long committedIndex = -1L;
        try {
            if (claimed.size() == 1) {
                committedIndex = metadataCommandGateway.submit(claimed.get(0).command());
            } else {
                List<MetadataCommand> commands = new ArrayList<>(claimed.size());
                for (ClaimedEntry entry : claimed) {
                    commands.add(entry.command());
                }
                committedIndex = metadataCommandGateway.submitBatch(commands);
            }
        } catch (Throwable throwable) {
            String firstContext = claimed.get(0).context();
            int size = claimed.size();
            logThrottledWarning(() -> "[CLUSTER] metadata submit threw exception, batchSize=" + size
                + ", context=" + firstContext + ", error=" + throwable.getMessage());
        }

        boolean success = committedIndex >= 0L;
        if (success) {
            submittedCount.addAndGet(claimed.size());
        } else {
            failedCount.addAndGet(claimed.size());
        }

        long completedAt = System.currentTimeMillis();
        for (ClaimedEntry entry : claimed) {
            boolean[] needRequeue = {false};
            int[] attemptsHolder = {0};
            slots.computeIfPresent(entry.key(), (ignored, slot) -> {
                slot.inFlight = false;
                if (slot.generation != entry.generation()) {
                    slot.queued = true;
                    needRequeue[0] = true;
                    return slot;
                }
                if (success) {
                    return null;
                }
                slot.attempts++;
                attemptsHolder[0] = slot.attempts;
                slot.nextRetryAtMs = completedAt + retryIntervalMs;
                return slot;
            });

            if (needRequeue[0]) {
                enqueueKey(entry.key(), entry.context());
            } else if (!success && attemptsHolder[0] > 0) {
                int attempts = attemptsHolder[0];
                logThrottledWarning(() -> "[CLUSTER] metadata submit failed, command queued for retry"
                    + ", context=" + entry.context() + ", attempts=" + attempts);
            }
        }
    }

    private record ClaimedEntry(String key, MetadataCommand command, String context, long generation) {
    }

    private void enqueueKey(String key, String context) {
        if (readyQueue.offer(key)) {
            return;
        }
        slots.computeIfPresent(key, (ignored, slot) -> {
            slot.queued = false;
            slot.nextRetryAtMs = 0L;
            return slot;
        });
        logThrottledWarning(() -> "[CLUSTER] metadata ready queue is full, deferred to retry scanner"
            + ", context=" + context + ", queueSize=" + readyQueue.size());
    }

    private void logThrottledWarning(java.util.function.Supplier<String> messageSupplier) {
        long now = System.currentTimeMillis();
        long last = lastWarnLogAtMs.get();
        if (now - last < LOG_THROTTLE_INTERVAL_MS) {
            return;
        }
        if (!lastWarnLogAtMs.compareAndSet(last, now)) {
            return;
        }
        logger.warning(messageSupplier);
    }

    private static final class KeySlot {
        private MetadataCommand latestCommand;
        private String latestContext;
        private long generation;
        private boolean queued;
        private boolean inFlight;
        private int attempts;
        private long nextRetryAtMs;
    }
}
