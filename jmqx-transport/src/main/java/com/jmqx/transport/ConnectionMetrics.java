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

package com.jmqx.transport;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @author liucaiwen
 * @date 2026/4/5
 */
public class ConnectionMetrics {
    // Active connection count
    private final AtomicInteger activeConnections = new AtomicInteger();
    // Inbound bytes
    private final AtomicLong inboundBytes = new AtomicLong();
    // Outbound bytes
    private final AtomicLong outboundBytes = new AtomicLong();

    public void onConnected() {
        activeConnections.incrementAndGet();
    }

    public void onDisconnected() {
        activeConnections.updateAndGet(v -> Math.max(v - 1, 0));
    }

    public int getActiveConnections() {
        return activeConnections.get();
    }

    public void addInboundBytes(long bytes) {
        if (bytes <= 0) {
            return;
        }
        inboundBytes.addAndGet(bytes);
    }

    public void addOutboundBytes(long bytes) {
        if (bytes <= 0) {
            return;
        }
        outboundBytes.addAndGet(bytes);
    }

    public long getInboundBytes() {
        return inboundBytes.get();
    }

    public long getOutboundBytes() {
        return outboundBytes.get();
    }
}
