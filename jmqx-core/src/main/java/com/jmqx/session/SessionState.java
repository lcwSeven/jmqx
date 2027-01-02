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

import io.netty.util.Timeout;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unified session state machine supporting MQTT 3.1.1 Clean Session and MQTT 5.0 Session Expiry / Receive Maximum / MQueue / Will Delay.
 */
public final class SessionState {
    public static final int DEFAULT_RECEIVE_MAXIMUM = 65535;
    public static final long INFINITE_SESSION_EXPIRY_SECONDS = 0xFFFFFFFFL;

    private final String clientId;
    private final OfflineMessageQueue mqueue;
    private final AtomicBoolean online = new AtomicBoolean(false);
    private volatile boolean persistent;
    private volatile long sessionExpiryIntervalSeconds;
    private volatile int receiveMaximum;
    private volatile int maxPacketSize;
    private volatile long disconnectedAtMs;
    private volatile Timeout sessionExpiryTimeout;
    private volatile Timeout willDelayTimeout;

    public SessionState(String clientId, int mqueueCapacity, OfflineMessageQueue.OverflowPolicy overflowPolicy) {
        this.clientId = clientId;
        this.mqueue = new OfflineMessageQueue(mqueueCapacity, overflowPolicy);
        this.receiveMaximum = DEFAULT_RECEIVE_MAXIMUM;
    }

    public String clientId() {
        return clientId;
    }

    public boolean isOnline() {
        return online.get();
    }

    public void setOnline(boolean isOnline) {
        this.online.set(isOnline);
        if (isOnline) {
            this.disconnectedAtMs = 0L;
        }
    }

    public boolean isPersistent() {
        return persistent;
    }

    public void setPersistent(boolean persistent) {
        this.persistent = persistent;
    }

    public long sessionExpiryIntervalSeconds() {
        return sessionExpiryIntervalSeconds;
    }

    public void setSessionExpiryIntervalSeconds(long seconds) {
        this.sessionExpiryIntervalSeconds = Math.max(0L, seconds);
    }

    public int receiveMaximum() {
        return receiveMaximum;
    }

    public void setReceiveMaximum(int receiveMaximum) {
        this.receiveMaximum = receiveMaximum <= 0 ? DEFAULT_RECEIVE_MAXIMUM : Math.min(receiveMaximum, DEFAULT_RECEIVE_MAXIMUM);
    }

    public int maxPacketSize() {
        return maxPacketSize;
    }

    public void setMaxPacketSize(int maxPacketSize) {
        this.maxPacketSize = Math.max(0, maxPacketSize);
    }

    public long disconnectedAtMs() {
        return disconnectedAtMs;
    }

    public void setDisconnectedAtMs(long disconnectedAtMs) {
        this.disconnectedAtMs = disconnectedAtMs;
    }

    public OfflineMessageQueue mqueue() {
        return mqueue;
    }

    public void setSessionExpiryTimeout(Timeout timeout) {
        Timeout prev = this.sessionExpiryTimeout;
        this.sessionExpiryTimeout = timeout;
        if (prev != null && prev != timeout) {
            prev.cancel();
        }
    }

    public void cancelSessionExpiryTimeout() {
        Timeout prev = this.sessionExpiryTimeout;
        this.sessionExpiryTimeout = null;
        if (prev != null) {
            prev.cancel();
        }
    }

    public void setWillDelayTimeout(Timeout timeout) {
        Timeout prev = this.willDelayTimeout;
        this.willDelayTimeout = timeout;
        if (prev != null && prev != timeout) {
            prev.cancel();
        }
    }

    public void cancelWillDelayTimeout() {
        Timeout prev = this.willDelayTimeout;
        this.willDelayTimeout = null;
        if (prev != null) {
            prev.cancel();
        }
    }

    public void cancelAllTimers() {
        cancelSessionExpiryTimeout();
        cancelWillDelayTimeout();
    }
}
