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

package com.jmqx.examples.spi;

import com.jmqx.spi.BrokerLifecycleHook;
import com.jmqx.spi.ClientConnectedEvent;
import com.jmqx.spi.ClientDisconnectedEvent;
import com.jmqx.spi.MessagePublishedEvent;

import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Sample {@link BrokerLifecycleHook} that logs client lifecycle and publish events.
 */
public final class AuditLifecycleHook implements BrokerLifecycleHook {
    private static final Logger LOG = Logger.getLogger(AuditLifecycleHook.class.getName());

    private final AtomicLong eventCount = new AtomicLong();

    @Override
    public String name() {
        return "audit-lifecycle-hook";
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public void onClientConnected(ClientConnectedEvent event) {
        eventCount.incrementAndGet();
        LOG.info(() -> "[AUDIT] connected clientId=" + event.clientId()
            + ", username=" + event.username()
            + ", protocol=" + event.protocolVersion());
    }

    @Override
    public void onMessagePublished(MessagePublishedEvent event) {
        eventCount.incrementAndGet();
        LOG.info(() -> "[AUDIT] published clientId=" + event.clientId()
            + ", topic=" + event.topic()
            + ", qos=" + event.qos()
            + ", bytes=" + event.payload().length);
    }

    @Override
    public void onClientDisconnected(ClientDisconnectedEvent event) {
        eventCount.incrementAndGet();
        LOG.info(() -> "[AUDIT] disconnected clientId=" + event.clientId()
            + ", graceful=" + event.graceful());
    }

    public long eventCount() {
        return eventCount.get();
    }
}
