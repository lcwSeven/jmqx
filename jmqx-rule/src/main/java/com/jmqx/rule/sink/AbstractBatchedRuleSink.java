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

package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;
import com.jmqx.rule.SinkMetrics;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Base class for isolated asynchronous micro-batch sinks.
 * Each sink has its own bounded queue and virtual-thread consumer, supporting batching, backoff retries, drop counts, and dead-letter counts.
 */
public abstract class AbstractBatchedRuleSink implements RuleSink {
    private static final Logger LOG = Logger.getLogger(AbstractBatchedRuleSink.class.getName());
    public static final int DEFAULT_QUEUE_CAPACITY = 8192;
    public static final int DEFAULT_MAX_BATCH_SIZE = 128;
    public static final long DEFAULT_MAX_LINGER_MS = 50L;
    public static final int DEFAULT_MAX_RETRIES = 2;

    private final String id;
    private final String type;
    private final ArrayBlockingQueue<RuleActionEvent> queue;
    private final int maxBatchSize;
    private final long maxLingerMs;
    private final int maxRetries;
    private final SinkMetrics metrics = new SinkMetrics();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final Thread worker;

    protected AbstractBatchedRuleSink(
        String id,
        String type,
        int queueCapacity,
        int maxBatchSize,
        long maxLingerMs,
        int maxRetries
    ) {
        this.id = id;
        this.type = type;
        this.queue = new ArrayBlockingQueue<>(Math.max(1, queueCapacity));
        this.maxBatchSize = Math.max(1, maxBatchSize);
        this.maxLingerMs = Math.max(1L, maxLingerMs);
        this.maxRetries = Math.max(0, maxRetries);
        this.worker = Thread.ofVirtual()
            .name("jmqx-rule-sink-" + type + "-" + id)
            .start(this::consumeLoop);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public boolean accept(RuleActionEvent event) {
        if (!running.get() || event == null) {
            return false;
        }
        if (queue.offer(event)) {
            metrics.recordEnqueued();
            return true;
        }
        metrics.recordDropped();
        return false;
    }

    @Override
    public SinkMetrics.Snapshot metrics() {
        return metrics.snapshot();
    }

    protected abstract void writeBatch(List<RuleActionEvent> batch) throws Exception;

    private void consumeLoop() {
        List<RuleActionEvent> batch = new ArrayList<>(maxBatchSize);
        while (running.get() || !queue.isEmpty()) {
            try {
                batch.clear();
                RuleActionEvent first = queue.poll(maxLingerMs, TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                batch.add(first);
                queue.drainTo(batch, maxBatchSize - 1);
                deliverWithRetry(batch);
            } catch (InterruptedException ignored) {
                if (!running.get() && queue.isEmpty()) {
                    Thread.currentThread().interrupt();
                    break;
                }
            } catch (Throwable throwable) {
                LOG.log(Level.WARNING, "[RULE][SINK] loop error id=" + id, throwable);
            }
        }
    }

    private void deliverWithRetry(List<RuleActionEvent> batch) {
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                writeBatch(batch);
                metrics.recordDelivered(batch.size());
                return;
            } catch (Exception exception) {
                if (attempt >= maxRetries) {
                    metrics.recordDeadLetter(batch.size());
                    LOG.log(Level.WARNING, "[RULE][SINK] dead-letter batch size=" + batch.size()
                        + ", id=" + id + ", error=" + exception.getMessage());
                    return;
                }
                metrics.recordRetry();
                long backoffMs = 20L * (1L << Math.min(attempt, 4));
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    metrics.recordDeadLetter(batch.size());
                    return;
                }
            }
        }
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        worker.interrupt();
        try {
            worker.join(2000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
