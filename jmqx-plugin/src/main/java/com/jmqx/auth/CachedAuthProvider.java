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

package com.jmqx.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.jmqx.protocol.AuthResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Authentication provider wrapper backed by a bounded Caffeine W-TinyLFU cache (prevents unbounded memory growth from large numbers of clients).
 *
 * <p>The cache key covers the whole credential triple (clientId, username, password). Keying by clientId alone
 * let anyone who knew a clientId reuse the cached ALLOW of the real client with an arbitrary password, and
 * let a single failed attempt poison the clientId for the real client until the entry expired.</p>
 *
 * @author liucaiwen
 * @date 2026/4/4
 */
public class CachedAuthProvider implements AuthProvider {
    public static final long DEFAULT_MAX_SIZE = 200_000L;

    // U+0000 is not allowed anywhere in MQTT strings, so it cannot collide with clientId/username content.
    private static final char KEY_SEPARATOR = '\0';

    private final AuthProvider delegate;
    private final long ttlMillis;
    private final Cache<String, AuthResult> cache;

    public CachedAuthProvider(AuthProvider delegate, int ttlMillis) {
        this(delegate, ttlMillis, DEFAULT_MAX_SIZE);
    }

    public CachedAuthProvider(AuthProvider delegate, int ttlMillis, long maxSize) {
        this.delegate = delegate;
        this.ttlMillis = Math.max(ttlMillis, 0);
        long effectiveMaxSize = Math.max(1L, maxSize);
        this.cache = this.ttlMillis > 0
                ? Caffeine.newBuilder()
                        .maximumSize(effectiveMaxSize)
                        .expireAfterWrite(Duration.ofMillis(this.ttlMillis))
                        .build()
                : null;
    }

    @Override
    public AuthResult authenticateResult(AuthRequest request) {
        if (cache == null) {
            return delegate.authenticateResult(request);
        }
        String key = cacheKey(request);
        AuthResult cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        AuthResult result = delegate.authenticateResult(request);
        if (result != null) {
            cache.put(key, result);
        }
        return result;
    }

    @Override
    public AuthResult tryAuthenticateFast(AuthRequest request) {
        if (cache == null) {
            return delegate.tryAuthenticateFast(request);
        }
        String key = cacheKey(request);
        AuthResult cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        AuthResult fastResult = delegate.tryAuthenticateFast(request);
        if (fastResult != null) {
            cache.put(key, fastResult);
        }
        return fastResult;
    }

    @Override
    public CompletableFuture<AuthResult> authenticateAsync(AuthRequest request) {
        if (cache == null) {
            return delegate.authenticateAsync(request);
        }
        String key = cacheKey(request);
        AuthResult cached = cache.getIfPresent(key);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        return delegate.authenticateAsync(request).thenApply(result -> {
            if (result != null) {
                cache.put(key, result);
            }
            return result;
        });
    }

    public long estimatedCacheSize() {
        return cache == null ? 0L : cache.estimatedSize();
    }

    @Override
    public void evictCache(String clientId, String username) {
        if (cache != null) {
            String prefix = normalize(clientId) + KEY_SEPARATOR + normalize(username) + KEY_SEPARATOR;
            cache.asMap().keySet().removeIf(key -> key.startsWith(prefix));
        }
        delegate.evictCache(clientId, username);
    }

    @Override
    public void close() {
        if (cache != null) {
            cache.invalidateAll();
        }
        delegate.close();
    }

    /**
     * Builds the cache key for one credential triple. The password is stored as a SHA-256 digest so the
     * cache never retains the clear-text secret; the hash is not a security boundary, it only keeps the
     * clear password out of the heap.
     */
    private static String cacheKey(AuthRequest request) {
        return normalize(request.getClientId()) + KEY_SEPARATOR
            + normalize(request.getUsername()) + KEY_SEPARATOR
            + sha256Hex(request.getPassword());
    }

    private static String sha256Hex(String value) {
        if (value == null) {
            return "";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            // SHA-256 is mandatory for every JDK; unreachable in practice.
            throw new IllegalStateException("SHA-256 not available", exception);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value;
    }
}
