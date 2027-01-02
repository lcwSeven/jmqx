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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Async executor backed by JDK 25 virtual threads and a Semaphore bulkhead.
 * Prevents slow external Auth/ACL/I/O calls from blocking Netty EventLoops or spawning unbounded virtual threads.
 */
public final class VirtualThreadBulkheadExecutor implements AutoCloseable {
    private final String name;
    private final int maxConcurrency;
    private final int maxWaiters;
    private final long acquireTimeoutMs;
    private final Semaphore semaphore;
    private final ExecutorService executor;
    private final AtomicInteger inFlight = new AtomicInteger(0);
    private final AtomicLong rejectedCount = new AtomicLong(0L);
    private final AtomicLong completedCount = new AtomicLong(0L);
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public VirtualThreadBulkheadExecutor(String name, int maxConcurrency, int maxWaiters, long acquireTimeoutMs) {
        this.name = (name == null || name.isBlank()) ? "jmqx-vt-bulkhead" : name;
        this.maxConcurrency = Math.max(1, maxConcurrency);
        this.maxWaiters = Math.max(0, maxWaiters);
        this.acquireTimeoutMs = Math.max(1L, acquireTimeoutMs);
        this.semaphore = new Semaphore(this.maxConcurrency);
        this.executor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name(this.name + "-", 0).factory()
        );
    }

    public <T> CompletableFuture<T> submitAsync(Supplier<CompletableFuture<T>> taskSupplier) {
        if (closed.get() || taskSupplier == null) {
            rejectedCount.incrementAndGet();
            return failedFuture(new RejectedExecutionException(name + " is closed"));
        }
        int limit = maxConcurrency + maxWaiters;
        int current = inFlight.incrementAndGet();
        if (current > limit) {
            inFlight.decrementAndGet();
            rejectedCount.incrementAndGet();
            return failedFuture(new RejectedExecutionException(name + " bulkhead full (limit=" + limit + ")"));
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        boolean acquiredImmediately = semaphore.tryAcquire();
        try {
            executor.execute(() -> runTask(taskSupplier, result, acquiredImmediately));
        } catch (RejectedExecutionException exception) {
            if (acquiredImmediately) {
                semaphore.release();
            }
            inFlight.decrementAndGet();
            rejectedCount.incrementAndGet();
            result.completeExceptionally(exception);
        }
        return result;
    }

    private <T> void runTask(
            Supplier<CompletableFuture<T>> taskSupplier,
            CompletableFuture<T> result,
            boolean acquiredImmediately
    ) {
        boolean acquired = acquiredImmediately;
        try {
            if (!acquired) {
                acquired = semaphore.tryAcquire(acquireTimeoutMs, TimeUnit.MILLISECONDS);
                if (!acquired) {
                    rejectedCount.incrementAndGet();
                    inFlight.decrementAndGet();
                    result.completeExceptionally(new RejectedExecutionException(
                            name + " bulkhead acquire timeout (" + acquireTimeoutMs + "ms)"));
                    return;
                }
            }
            CompletableFuture<T> inner = taskSupplier.get();
            if (inner == null) {
                completedCount.incrementAndGet();
                semaphore.release();
                inFlight.decrementAndGet();
                result.complete(null);
                return;
            }
            inner.whenComplete((value, error) -> {
                completedCount.incrementAndGet();
                semaphore.release();
                inFlight.decrementAndGet();
                if (error != null) {
                    result.completeExceptionally(error);
                } else {
                    result.complete(value);
                }
            });
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            if (acquired) {
                semaphore.release();
            }
            inFlight.decrementAndGet();
            rejectedCount.incrementAndGet();
            result.completeExceptionally(exception);
        } catch (Throwable throwable) {
            if (acquired) {
                semaphore.release();
            }
            inFlight.decrementAndGet();
            result.completeExceptionally(throwable);
        }
    }

    public int maxConcurrency() {
        return maxConcurrency;
    }

    public int activePermits() {
        return maxConcurrency - semaphore.availablePermits();
    }

    public int inFlightCount() {
        return inFlight.get();
    }

    public long rejectedCount() {
        return rejectedCount.get();
    }

    public long completedCount() {
        return completedCount.get();
    }

    public void shutdown() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }

    @Override
    public void close() {
        shutdown();
    }

    private static <T> CompletableFuture<T> failedFuture(Throwable throwable) {
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(throwable);
        return future;
    }
}
