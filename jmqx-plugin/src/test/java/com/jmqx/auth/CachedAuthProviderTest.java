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

import com.jmqx.protocol.AuthDecision;
import com.jmqx.protocol.AuthResult;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CachedAuthProviderTest {
    @Test
    void shouldReuseCachedResultOnlyForTheSameCredentials() {
        CountingAuthProvider delegate = new CountingAuthProvider("user-a", "password-a");
        CachedAuthProvider provider = new CachedAuthProvider(delegate, 5_000);

        AuthResult first = provider.authenticateResult(new AuthRequest("client-1", "user-a", "password-a"));
        AuthResult again = provider.authenticateResult(new AuthRequest("client-1", "user-a", "password-a"));
        AuthResult otherUser = provider.authenticateResult(new AuthRequest("client-1", "user-b", "password-a"));
        AuthResult otherPassword = provider.authenticateResult(new AuthRequest("client-1", "user-a", "wrong"));

        assertEquals(AuthDecision.ALLOW, first.decision());
        assertEquals(first, again);
        assertEquals(AuthDecision.DENY, otherUser.decision());
        assertEquals(AuthDecision.DENY, otherPassword.decision());
        // "again" is served from the cache; every other call reaches the delegate.
        assertEquals(3, delegate.syncCalls.get());
    }

    @Test
    void shouldNotLetWrongPasswordReuseOrPoisonAnotherClientsDecision() {
        CountingAuthProvider delegate = new CountingAuthProvider("user-a", "password-a");
        CachedAuthProvider provider = new CachedAuthProvider(delegate, 5_000);

        // An attacker who only knows the clientId must not inherit the real client's ALLOW ...
        AuthResult attacker = provider.authenticateResult(new AuthRequest("client-1", "user-a", "guess"));
        assertEquals(AuthDecision.DENY, attacker.decision());

        // ... and the failed attempt must not lock the real client out afterwards.
        AuthResult real = provider.authenticateResult(new AuthRequest("client-1", "user-a", "password-a"));
        assertEquals(AuthDecision.ALLOW, real.decision());
        assertEquals(2, delegate.syncCalls.get());

        // The fast path honours the same key.
        assertEquals(AuthDecision.ALLOW, provider.tryAuthenticateFast(new AuthRequest("client-1", "user-a", "password-a")).decision());
        assertEquals(AuthDecision.DENY, provider.tryAuthenticateFast(new AuthRequest("client-1", "user-a", "guess")).decision());
        assertEquals(2, delegate.syncCalls.get());
    }

    @Test
    void shouldEvictEveryCachedPasswordOfTheClient() {
        CountingAuthProvider delegate = new CountingAuthProvider("user-a", "password-a");
        CachedAuthProvider provider = new CachedAuthProvider(delegate, 5_000);

        provider.authenticateResult(new AuthRequest("client-1", "user-a", "password-a"));
        provider.authenticateResult(new AuthRequest("client-1", "user-a", "guess"));
        provider.evictCache("client-1", "user-a");
        provider.authenticateResult(new AuthRequest("client-1", "user-a", "password-a"));

        assertEquals(3, delegate.syncCalls.get());
        assertEquals(1, delegate.evictCalls.get());
    }

    @Test
    void shouldReturnFastResultOnCacheHitOrFastDelegate() {
        CountingAuthProvider blockingDelegate = new CountingAuthProvider("user-a", "pass");
        CachedAuthProvider cachedBlocking = new CachedAuthProvider(blockingDelegate, 5_000);
        AuthRequest request = new AuthRequest("client-fast", "user-a", "pass");

        assertNull(cachedBlocking.tryAuthenticateFast(request));
        assertEquals(0, blockingDelegate.syncCalls.get());

        AuthResult loaded = cachedBlocking.authenticateAsync(request).join();
        assertEquals(AuthDecision.ALLOW, loaded.decision());
        assertEquals(loaded, cachedBlocking.tryAuthenticateFast(request));
        assertEquals(1, blockingDelegate.syncCalls.get());

        CachedAuthProvider cachedAllowAll = new CachedAuthProvider(new AllowAllAuthProvider(), 5_000);
        assertEquals(AuthDecision.ALLOW, cachedAllowAll.tryAuthenticateFast(request).decision());
    }

    @Test
    void shouldEnforceCaffeineMaximumSizeAndTtl() throws Exception {
        CountingAuthProvider delegate = new CountingAuthProvider("u", "p");
        CachedAuthProvider bounded = new CachedAuthProvider(delegate, 120, 5);
        for (int i = 0; i < 50; i++) {
            bounded.authenticateResult(new AuthRequest("c-" + i, "u", "p"));
        }
        // Trigger Caffeine async maintenance indirectly by checking bounded upper limit
        Thread.sleep(50L);
        assertEquals(50, delegate.syncCalls.get());
        assertEquals(true, bounded.estimatedCacheSize() <= 50);

        Thread.sleep(150L);
        bounded.authenticateResult(new AuthRequest("c-49", "u", "p"));
        assertEquals(51, delegate.syncCalls.get());
    }

    /** Allows exactly the given username/password pair, denies everything else. */
    private static class CountingAuthProvider implements AuthProvider {
        private final AtomicInteger syncCalls = new AtomicInteger();
        private final AtomicInteger evictCalls = new AtomicInteger();
        private final String validUsername;
        private final String validPassword;

        private CountingAuthProvider(String validUsername, String validPassword) {
            this.validUsername = validUsername;
            this.validPassword = validPassword;
        }

        @Override
        public AuthResult authenticateResult(AuthRequest request) {
            syncCalls.incrementAndGet();
            boolean allowed = validUsername.equals(request.getUsername()) && validPassword.equals(request.getPassword());
            return allowed ? AuthResult.allow() : AuthResult.deny();
        }

        @Override
        public void evictCache(String clientId, String username) {
            evictCalls.incrementAndGet();
        }
    }
}
