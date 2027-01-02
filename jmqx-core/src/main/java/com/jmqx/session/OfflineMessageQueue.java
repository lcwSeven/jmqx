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

package com.jmqx.session;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Bounded offline and flow-control backpressure queue (one thread-safe instance per session).
 */
public final class OfflineMessageQueue {
    public static final int DEFAULT_MAX_CAPACITY = 1000;

    public enum OverflowPolicy {
        DROP_OLDEST,
        DROP_NEWEST,
        DISCONNECT
    }

    public enum EnqueueResult {
        ENQUEUED,
        DROPPED_NEWEST,
        DROPPED_OLDEST_AND_ENQUEUED,
        OVERFLOW_DISCONNECT
    }

    private final int maxCapacity;
    private final OverflowPolicy overflowPolicy;
    private final Deque<QueuedPublish> queue = new ArrayDeque<>();
    private final AtomicLong droppedCount = new AtomicLong(0);

    public OfflineMessageQueue() {
        this(DEFAULT_MAX_CAPACITY, OverflowPolicy.DROP_OLDEST);
    }

    public OfflineMessageQueue(int maxCapacity, OverflowPolicy overflowPolicy) {
        this.maxCapacity = Math.max(1, maxCapacity);
        this.overflowPolicy = overflowPolicy == null ? OverflowPolicy.DROP_OLDEST : overflowPolicy;
    }

    public synchronized EnqueueResult enqueue(QueuedPublish message) {
        return enqueue(message, null);
    }

    public synchronized EnqueueResult enqueue(QueuedPublish message, Consumer<QueuedPublish> onEvicted) {
        if (message == null) {
            return EnqueueResult.DROPPED_NEWEST;
        }
        long now = System.currentTimeMillis();
        if (message.isExpired(now)) {
            droppedCount.incrementAndGet();
            return EnqueueResult.DROPPED_NEWEST;
        }
        if (queue.size() < maxCapacity) {
            queue.addLast(message);
            return EnqueueResult.ENQUEUED;
        }
        return switch (overflowPolicy) {
            case DROP_OLDEST -> {
                QueuedPublish evicted = queue.pollFirst();
                droppedCount.incrementAndGet();
                queue.addLast(message);
                if (onEvicted != null && evicted != null) {
                    onEvicted.accept(evicted);
                }
                yield EnqueueResult.DROPPED_OLDEST_AND_ENQUEUED;
            }
            case DROP_NEWEST -> {
                droppedCount.incrementAndGet();
                yield EnqueueResult.DROPPED_NEWEST;
            }
            case DISCONNECT -> EnqueueResult.OVERFLOW_DISCONNECT;
        };
    }

    public synchronized QueuedPublish pollValid(long nowMs) {
        return pollValid(nowMs, null);
    }

    public synchronized QueuedPublish pollValid(long nowMs, Consumer<QueuedPublish> onExpired) {
        while (!queue.isEmpty()) {
            QueuedPublish head = queue.pollFirst();
            if (head != null && !head.isExpired(nowMs)) {
                return head;
            }
            droppedCount.incrementAndGet();
            if (onExpired != null && head != null) {
                onExpired.accept(head);
            }
        }
        return null;
    }

    public synchronized boolean isEmpty() {
        return queue.isEmpty();
    }

    public synchronized int size() {
        return queue.size();
    }

    public synchronized void clear() {
        queue.clear();
    }

    public long droppedCount() {
        return droppedCount.get();
    }

    public int maxCapacity() {
        return maxCapacity;
    }

    public OverflowPolicy overflowPolicy() {
        return overflowPolicy;
    }
}
