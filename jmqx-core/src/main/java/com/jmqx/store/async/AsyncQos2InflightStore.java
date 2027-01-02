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

import com.jmqx.store.qos.Qos2InboundInflightMessage;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.qos.Qos2OutboundInflightMessage;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Asynchronous wrapper for QoS 2 inflight storage.
 *
 * @author liucaiwen
 * @date 2026/4/13
 */
public class AsyncQos2InflightStore implements Qos2InflightStore {
    private static final Logger LOG = Logger.getLogger(AsyncQos2InflightStore.class.getName());

    private final Qos2InflightStore delegate;
    private final SharedAsyncStoreExecutor executor;
    private final boolean closeExecutorOnClose;
    private final AtomicBoolean closedDropLogged = new AtomicBoolean(false);

    public AsyncQos2InflightStore(Qos2InflightStore delegate, int queueCapacity, int workerCount, long enqueueTimeoutMs) {
        this.delegate = delegate == null ? Qos2InflightStore.NOOP : delegate;
        this.executor = new SharedAsyncStoreExecutor("jmqx-qos2-store", queueCapacity, workerCount, enqueueTimeoutMs);
        this.closeExecutorOnClose = true;
    }

    public AsyncQos2InflightStore(Qos2InflightStore delegate, SharedAsyncStoreExecutor sharedExecutor) {
        this.delegate = delegate == null ? Qos2InflightStore.NOOP : delegate;
        this.executor = sharedExecutor == null
                ? new SharedAsyncStoreExecutor("jmqx-qos2-store", 20000, 1, 2)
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
            LOG.warning("[QOS2][ASYNC] executor closed, dropping pending " + operation + " (shutdown in progress)");
        }
        return true;
    }

    @Override
    public void saveOutbound(String clientId, Qos2OutboundInflightMessage message) {
        if (dropBecauseClosed("saveOutbound")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.saveOutbound(clientId, message));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS2][ASYNC] enqueue failed, fallback sync saveOutbound");
        delegate.saveOutbound(clientId, message);
    }

    @Override
    public void removeOutbound(String clientId, int packetId) {
        if (dropBecauseClosed("removeOutbound")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.removeOutbound(clientId, packetId));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS2][ASYNC] enqueue failed, fallback sync removeOutbound");
        delegate.removeOutbound(clientId, packetId);
    }

    @Override
    public void removeOutboundClient(String clientId) {
        if (dropBecauseClosed("removeOutboundClient")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.removeOutboundClient(clientId));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS2][ASYNC] enqueue failed, fallback sync removeOutboundClient");
        delegate.removeOutboundClient(clientId);
    }

    /** Same strip as the client's other writes, so the task lands behind them; see {@link Qos2InflightStore#runAfterPendingWrites}. */
    @Override
    public void runAfterPendingWrites(String clientId, Runnable task) {
        if (executor.isClosed()) {
            return;
        }
        if (!executor.submit(clientId, task)) {
            LOG.warning("[QOS2][ASYNC] enqueue failed, fallback sync follow-up task");
            task.run();
        }
    }

    @Override
    public List<Qos2OutboundInflightMessage> listOutbound(String clientId) {
        return delegate.listOutbound(clientId);
    }

    @Override
    public int maxOutboundPacketId(String clientId) {
        return delegate.maxOutboundPacketId(clientId);
    }

    @Override
    public void saveInbound(String clientId, Qos2InboundInflightMessage message) {
        if (dropBecauseClosed("saveInbound")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.saveInbound(clientId, message));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS2][ASYNC] enqueue failed, fallback sync saveInbound");
        delegate.saveInbound(clientId, message);
    }

    @Override
    public void removeInbound(String clientId, int packetId) {
        if (dropBecauseClosed("removeInbound")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.removeInbound(clientId, packetId));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS2][ASYNC] enqueue failed, fallback sync removeInbound");
        delegate.removeInbound(clientId, packetId);
    }

    @Override
    public void removeInboundClient(String clientId) {
        if (dropBecauseClosed("removeInboundClient")) {
            return;
        }
        boolean accepted = executor.submit(clientId, () -> delegate.removeInboundClient(clientId));
        if (accepted) {
            return;
        }
        LOG.warning("[QOS2][ASYNC] enqueue failed, fallback sync removeInboundClient");
        delegate.removeInboundClient(clientId);
    }

    @Override
    public Optional<Qos2InboundInflightMessage> getInbound(String clientId, int packetId) {
        return delegate.getInbound(clientId, packetId);
    }

    @Override
    public List<Qos2InboundInflightMessage> listInbound(String clientId) {
        return delegate.listInbound(clientId);
    }

    @Override
    public void close() {
        if (closeExecutorOnClose) {
            executor.close();
        }
        delegate.close();
    }
}
