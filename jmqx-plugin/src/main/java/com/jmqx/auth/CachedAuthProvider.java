package com.jmqx.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.jmqx.protocol.AuthResult;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Authentication provider wrapper backed by a bounded Caffeine W-TinyLFU cache (prevents unbounded memory growth from large numbers of clients).
 *
 * @author liucaiwen
 * @date 2026/4/4
 */
public class CachedAuthProvider implements AuthProvider {
    public static final long DEFAULT_MAX_SIZE = 200_000L;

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
        String key = normalizeKey(request.getClientId());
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
        String key = normalizeKey(request.getClientId());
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
        String key = normalizeKey(request.getClientId());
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
        String key = normalizeKey(clientId);
        if (cache != null && !key.isEmpty()) {
            cache.invalidate(key);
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

    private static String normalizeKey(String value) {
        return value == null ? "" : value;
    }
}
