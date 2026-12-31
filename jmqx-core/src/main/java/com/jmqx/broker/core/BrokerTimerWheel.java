package com.jmqx.broker.core;

import io.netty.util.HashedWheelTimer;
import io.netty.util.Timeout;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Broker 统一时间轮（基于 Netty HashedWheelTimer）。
 * 以 O(1) 注册与取消替代 DelayQueue 的 O(log n) 堆操作与僵尸任务堆积，
 * 用于 QoS 重试、Session 过期清理与 MQTT 5.0 Will 延迟发布。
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
