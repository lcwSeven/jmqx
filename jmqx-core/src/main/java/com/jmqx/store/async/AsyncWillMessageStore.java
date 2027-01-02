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

import com.jmqx.broker.core.WillMessage;
import com.jmqx.store.will.WillMessageStore;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Asynchronous wrapper for will message storage.
 *
 * @author liucaiwen
 * @date 2026/4/13
 */
public class AsyncWillMessageStore implements WillMessageStore {
    private static final Logger LOG = Logger.getLogger(AsyncWillMessageStore.class.getName());

    private final WillMessageStore delegate;
    private final SharedAsyncStoreExecutor executor;
    private final boolean closeExecutorOnClose;
    private final AtomicBoolean closedDropLogged = new AtomicBoolean(false);

    public AsyncWillMessageStore(WillMessageStore delegate, int queueCapacity, int workerCount, long enqueueTimeoutMs) {
        this.delegate = delegate == null ? WillMessageStore.NOOP : delegate;
        this.executor = new SharedAsyncStoreExecutor("jmqx-will-store", queueCapacity, workerCount, enqueueTimeoutMs);
        this.closeExecutorOnClose = true;
    }

    public AsyncWillMessageStore(WillMessageStore delegate, SharedAsyncStoreExecutor sharedExecutor) {
        this.delegate = delegate == null ? WillMessageStore.NOOP : delegate;
        this.executor = sharedExecutor == null
                ? new SharedAsyncStoreExecutor("jmqx-will-store", 20000, 1, 2)
                : sharedExecutor;
        this.closeExecutorOnClose = sharedExecutor == null;
    }

    /**
     * A full queue falls back to the synchronous path, but a closed executor must not: during shutdown the
     * delegate's RocksDB engine is released right after the executor, and touching it from a protocol thread
     * crashes the JVM natively.
     */
    private boolean dropBecauseClosed(String operation) {
        if (!executor.isClosed()) {
            return false;
        }
        if (closedDropLogged.compareAndSet(false, true)) {
            LOG.warning("[WILL][ASYNC] executor closed, dropping pending " + operation + " (shutdown in progress)");
        }
        return true;
    }

    @Override
    public void save(String clientId, WillMessage willMessage) {
        if (dropBecauseClosed("save")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.save(clientId, willMessage));
        if (accepted) {
            return;
        }
        LOG.warning("[WILL][ASYNC] enqueue failed, fallback sync save");
        delegate.save(clientId, willMessage);
    }

    @Override
    public Optional<WillMessage> get(String clientId) {
        return delegate.get(clientId);
    }

    @Override
    public void remove(String clientId) {
        if (dropBecauseClosed("remove")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.remove(clientId));
        if (accepted) {
            return;
        }
        LOG.warning("[WILL][ASYNC] enqueue failed, fallback sync remove");
        delegate.remove(clientId);
    }

    @Override
    public void close() {
        if (closeExecutorOnClose) {
            executor.close();
        }
        delegate.close();
    }
}
