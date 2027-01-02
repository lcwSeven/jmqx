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

package com.jmqx.redis;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.KeyValue;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe, long-lived multiplexed Redis client backed by Lettuce.
 * Eliminates the bottleneck of creating a new TCP socket for every authentication or ACL request.
 */
public final class LettuceRedisClient implements AutoCloseable {
    private final RedisURI uri;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Object lock = new Object();

    private volatile ClientResources resources;
    private volatile RedisClient client;
    private volatile StatefulRedisConnection<String, String> connection;

    public LettuceRedisClient(String host, int port, String password, int db, int timeoutMs) {
        String effectiveHost = (host == null || host.isBlank()) ? "127.0.0.1" : host.trim();
        int effectivePort = port <= 0 ? 6379 : port;
        int effectiveDb = Math.max(0, db);
        int effectiveTimeoutMs = Math.max(200, timeoutMs);

        RedisURI.Builder builder = RedisURI.builder()
                .withHost(effectiveHost)
                .withPort(effectivePort)
                .withDatabase(effectiveDb)
                .withTimeout(Duration.ofMillis(effectiveTimeoutMs));
        if (password != null && !password.isBlank()) {
            builder.withPassword(password.toCharArray());
        }
        this.uri = builder.build();
    }

    public String get(String key) {
        return ensureConnection().sync().get(key);
    }

    public CompletableFuture<String> getAsync(String key) {
        try {
            return ensureConnection().async().get(key).toCompletableFuture();
        } catch (Throwable throwable) {
            CompletableFuture<String> failed = new CompletableFuture<>();
            failed.completeExceptionally(throwable);
            return failed;
        }
    }

    public List<KeyValue<String, String>> mget(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return List.of();
        }
        return ensureConnection().sync().mget(keys.toArray(String[]::new));
    }

    public CompletableFuture<List<KeyValue<String, String>>> mgetAsync(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return CompletableFuture.completedFuture(List.of());
        }
        try {
            return ensureConnection().async().mget(keys.toArray(String[]::new)).toCompletableFuture();
        } catch (Throwable throwable) {
            CompletableFuture<List<KeyValue<String, String>>> failed = new CompletableFuture<>();
            failed.completeExceptionally(throwable);
            return failed;
        }
    }

    private StatefulRedisConnection<String, String> ensureConnection() {
        if (closed.get()) {
            throw new IllegalStateException("LettuceRedisClient is closed");
        }
        StatefulRedisConnection<String, String> current = this.connection;
        if (current != null && current.isOpen()) {
            return current;
        }
        synchronized (lock) {
            if (closed.get()) {
                throw new IllegalStateException("LettuceRedisClient is closed");
            }
            current = this.connection;
            if (current != null && current.isOpen()) {
                return current;
            }
            if (this.client == null) {
                this.resources = DefaultClientResources.builder()
                        .ioThreadPoolSize(2)
                        .computationThreadPoolSize(2)
                        .build();
                this.client = RedisClient.create(this.resources, this.uri);
                this.client.setOptions(ClientOptions.builder()
                        .autoReconnect(true)
                        .pingBeforeActivateConnection(false)
                        .build());
            }
            StatefulRedisConnection<String, String> opened = this.client.connect();
            this.connection = opened;
            return opened;
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        synchronized (lock) {
            StatefulRedisConnection<String, String> conn = this.connection;
            this.connection = null;
            if (conn != null) {
                try {
                    conn.close();
                } catch (Exception ignored) {
                }
            }
            RedisClient c = this.client;
            this.client = null;
            if (c != null) {
                try {
                    c.shutdown(Duration.ZERO, Duration.ofSeconds(1));
                } catch (Exception ignored) {
                }
            }
            ClientResources res = this.resources;
            this.resources = null;
            if (res != null) {
                try {
                    res.shutdown(0, 1, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
            }
        }
    }
}
