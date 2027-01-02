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

package com.jmqx.acl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * ACL authorizer wrapper backed by a bounded Caffeine W-TinyLFU cache (prevents unbounded memory growth from high-frequency topics).
 *
 * @author liucaiwen
 * @date 2026/4/4
 */
public class CachedAclAuthorizer implements AclAuthorizer {
    public static final long DEFAULT_MAX_SIZE = 500_000L;

    private final AclAuthorizer delegate;
    private final long ttlMillis;
    private final Cache<CacheKey, AclDecision> cache;

    public CachedAclAuthorizer(AclAuthorizer delegate, int ttlMillis) {
        this(delegate, ttlMillis, DEFAULT_MAX_SIZE);
    }

    public CachedAclAuthorizer(AclAuthorizer delegate, int ttlMillis, long maxSize) {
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
    public AclDecision authorize(AclRequest request) {
        if (cache == null) {
            return delegate.authorize(request);
        }
        CacheKey key = CacheKey.of(request);
        AclDecision cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        AclDecision decision = delegate.authorize(request);
        if (decision != null) {
            cache.put(key, decision);
        }
        return decision;
    }

    @Override
    public AclDecision tryAuthorizeFast(AclRequest request) {
        if (cache == null) {
            return delegate.tryAuthorizeFast(request);
        }
        CacheKey key = CacheKey.of(request);
        AclDecision cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        AclDecision fastDecision = delegate.tryAuthorizeFast(request);
        if (fastDecision != null) {
            cache.put(key, fastDecision);
        }
        return fastDecision;
    }

    @Override
    public CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
        if (cache == null) {
            return delegate.authorizeAsync(request);
        }
        CacheKey key = CacheKey.of(request);
        AclDecision cached = cache.getIfPresent(key);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        return delegate.authorizeAsync(request).thenApply(decision -> {
            if (decision != null) {
                cache.put(key, decision);
            }
            return decision;
        });
    }

    public long estimatedCacheSize() {
        return cache == null ? 0L : cache.estimatedSize();
    }

    @Override
    public void close() {
        if (cache != null) {
            cache.invalidateAll();
        }
        delegate.close();
    }

    private record CacheKey(String clientId, String username, String topic, AclAction action) {
        private static CacheKey of(AclRequest request) {
            return new CacheKey(
                    normalize(request.getClientId()),
                    normalize(request.getUsername()),
                    normalize(request.getTopic()),
                    request.getAction()
            );
        }

        private static String normalize(String v) {
            return v == null ? "" : v;
        }
    }
}
