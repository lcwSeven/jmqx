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

import io.netty.util.HashedWheelTimer;
import io.netty.util.Timeout;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unified broker timer wheel backed by Netty HashedWheelTimer.
 * Replaces DelayQueue O(log n) heap operations and zombie task buildup with O(1) scheduling and cancellation
 * for QoS retries, session expiry cleanup, and MQTT 5.0 delayed Will publishing.
 */
public final class BrokerTimerWheel implements AutoCloseable {
    private static final long DEFAULT_TICK_DURATION_MS = 100L;
    private static final int DEFAULT_TICKS_PER_WHEEL = 512;

    private final HashedWheelTimer timer;
    private final AtomicBoolean stopped = new AtomicBoolean(false);

    public BrokerTimerWheel() {
        this(DEFAULT_TICK_DURATION_MS, DEFAULT_TICKS_PER_WHEEL);
    }

    public BrokerTimerWheel(long tickDurationMs, int ticksPerWheel) {
        this.timer = new HashedWheelTimer(
                runnable -> {
                    Thread thread = new Thread(runnable, "jmqx-timer-wheel");
                    thread.setDaemon(true);
                    return thread;
                },
                Math.max(10L, tickDurationMs),
                TimeUnit.MILLISECONDS,
                Math.max(64, ticksPerWheel)
        );
        this.timer.start();
    }

    public Timeout schedule(Runnable task, long delayMs) {
        if (task == null || stopped.get()) {
            return null;
        }
        return timer.newTimeout(timeout -> {
            if (!timeout.isCancelled() && !stopped.get()) {
                task.run();
            }
        }, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
    }

    public void stop() {
        if (stopped.compareAndSet(false, true)) {
            timer.stop();
        }
    }

    @Override
    public void close() {
        stop();
    }
}
