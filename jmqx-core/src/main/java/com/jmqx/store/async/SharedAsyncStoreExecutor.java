package com.jmqx.store.async;

import java.util.Objects;

/**
 * Shared asynchronous storage executor.
 * Created once at startup and reused across multiple async storage wrappers to reduce thread pool count.
 *
 * @author liucaiwen
 * @date 2026/4/13
 */
public class SharedAsyncStoreExecutor implements AutoCloseable {
    private final AsyncStoreExecutor delegate;

    public SharedAsyncStoreExecutor(int queueCapacity, int workerCount, long enqueueTimeoutMs) {
        this("jmqx-store-async", queueCapacity, workerCount, enqueueTimeoutMs);
    }

    public SharedAsyncStoreExecutor(
            String workerNamePrefix,
            int queueCapacity,
            int workerCount,
            long enqueueTimeoutMs
    ) {
        this.delegate = new AsyncStoreExecutor(
                Objects.requireNonNullElse(workerNamePrefix, "jmqx-store-async"),
                queueCapacity,
                workerCount,
                enqueueTimeoutMs
        );
    }

    boolean submit(Runnable runnable) {
        return delegate.submit(runnable);
    }

    /**
     * Submits a task bound to {@code key}; see {@link AsyncStoreExecutor#submit(String, Runnable)}.
     */
    boolean submit(String key, Runnable runnable) {
        return delegate.submit(key, runnable);
    }

    /**
     * Returns true once {@link #close()} has started; see {@link AsyncStoreExecutor#isClosed()}.
     */
    boolean isClosed() {
        return delegate.isClosed();
    }

    @Override
    public void close() {
        delegate.close();
    }
}

