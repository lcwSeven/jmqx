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

import com.jmqx.store.qos.Qos1InflightMessage;
import com.jmqx.store.qos.Qos1InflightStore;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Asynchronous wrapper for QoS 1 inflight storage.
 *
 * @author liucaiwen
 * @date 2026/4/13
 */
public class AsyncQos1InflightStore implements Qos1InflightStore {
    private static final Logger LOG = Logger.getLogger(AsyncQos1InflightStore.class.getName());

    private final Qos1InflightStore delegate;
    private final SharedAsyncStoreExecutor executor;
    private final boolean closeExecutorOnClose;
    private final AtomicBoolean closedDropLogged = new AtomicBoolean(false);

    public AsyncQos1InflightStore(Qos1InflightStore delegate, int queueCapacity, int workerCount, long enqueueTimeoutMs) {
        this.delegate = delegate == null ? Qos1InflightStore.NOOP : delegate;
        this.executor = new SharedAsyncStoreExecutor("jmqx-qos1-store", queueCapacity, workerCount, enqueueTimeoutMs);
        this.closeExecutorOnClose = true;
    }

    public AsyncQos1InflightStore(Qos1InflightStore delegate, SharedAsyncStoreExecutor sharedExecutor) {
        this.delegate = delegate == null ? Qos1InflightStore.NOOP : delegate;
        this.executor = sharedExecutor == null
                ? new SharedAsyncStoreExecutor("jmqx-qos1-store", 20000, 1, 2)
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
            LOG.warning("[QOS1][ASYNC] executor closed, dropping pending " + operation + " (shutdown in progress)");
        }
        return true;
    }

    @Override
    public void save(String clientId, Qos1InflightMessage message) {
        if (dropBecauseClosed("save")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.save(clientId, message));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS1][ASYNC] enqueue failed, fallback sync save");
        delegate.save(clientId, message);
    }

    @Override
    public void remove(String clientId, int packetId) {
        if (dropBecauseClosed("remove")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.remove(clientId, packetId));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS1][ASYNC] enqueue failed, fallback sync remove");
        delegate.remove(clientId, packetId);
    }

    @Override
    public void removeClient(String clientId) {
        if (dropBecauseClosed("removeClient")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.removeClient(clientId));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS1][ASYNC] enqueue failed, fallback sync removeClient");
        delegate.removeClient(clientId);
    }

    /**
     * Follow-up work (such as deleting the message's offline-queue copy) is queued on the client's own
     * strip, behind the inflight save, so it can never run ahead of it.
     */
    @Override
    public void runAfterPendingWrites(String clientId, Runnable task) {
        if (executor.isClosed()) {
            return;
        }
        boolean accepted = executor.submit(clientId, task);
        if (!accepted) {
            LOG.warning("[QOS1][ASYNC] enqueue failed, fallback sync follow-up task");
            task.run();
        }
    }

    @Override
    public List<Qos1InflightMessage> listByClient(String clientId) {
        return delegate.listByClient(clientId);
    }

    @Override
    public int maxPacketId(String clientId) {
        return delegate.maxPacketId(clientId);
    }

    @Override
    public void close() {
        if (closeExecutorOnClose) {
            executor.close();
        }
        delegate.close();
    }
}
