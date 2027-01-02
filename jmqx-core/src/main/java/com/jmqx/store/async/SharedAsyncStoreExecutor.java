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
