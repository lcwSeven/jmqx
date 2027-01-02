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

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChainedAuthProviderTest {
    @Test
    void shouldContinueUntilProviderAllows() {
        CountingAuthProvider first = new CountingAuthProvider(AuthResult.notFound());
        CountingAuthProvider second = new CountingAuthProvider(AuthResult.allow(true));
        CountingAuthProvider third = new CountingAuthProvider(AuthResult.deny());
        ChainedAuthProvider provider = new ChainedAuthProvider(List.of(first, second, third));

        AuthResult result = provider.authenticateResult(new AuthRequest("client-1", "u", "p"));

        assertEquals(AuthDecision.ALLOW, result.decision());
        assertTrue(result.superuser());
        assertEquals(1, first.syncCalls.get());
        assertEquals(1, second.syncCalls.get());
        assertEquals(0, third.syncCalls.get());
    }

    @Test
    void shouldStopWhenProviderDenies() {
        CountingAuthProvider first = new CountingAuthProvider(AuthResult.notFound());
        CountingAuthProvider second = new CountingAuthProvider(AuthResult.deny());
        CountingAuthProvider third = new CountingAuthProvider(AuthResult.allow());
        ChainedAuthProvider provider = new ChainedAuthProvider(List.of(first, second, third));

        AuthResult result = provider.authenticateResult(new AuthRequest("client-1", "u", "p"));

        assertEquals(AuthDecision.DENY, result.decision());
        assertEquals(1, first.syncCalls.get());
        assertEquals(1, second.syncCalls.get());
        assertEquals(0, third.syncCalls.get());
    }

    @Test
    void shouldSupportAsyncTraversal() {
        CountingAuthProvider first = new CountingAuthProvider(AuthResult.notFound());
        CountingAuthProvider second = new CountingAuthProvider(AuthResult.allow());
        ChainedAuthProvider provider = new ChainedAuthProvider(List.of(first, second));

        AuthResult result = provider.authenticateAsync(new AuthRequest("client-1", "u", "p")).join();

        assertEquals(AuthDecision.ALLOW, result.decision());
        assertEquals(1, first.asyncCalls.get());
        assertEquals(1, second.asyncCalls.get());
    }

    @Test
    void shouldResolveFastPathOnlyWhenVisitedProvidersAreNonBlocking() {
        ChainedAuthProvider fastChain = new ChainedAuthProvider(List.of(new AllowAllAuthProvider()));
        assertEquals(
            AuthDecision.ALLOW,
            fastChain.tryAuthenticateFast(new AuthRequest("client-1", "u", "p")).decision()
        );

        ChainedAuthProvider mixedChain = new ChainedAuthProvider(
            List.of(new CountingAuthProvider(AuthResult.allow()))
        );
        assertNull(mixedChain.tryAuthenticateFast(new AuthRequest("client-1", "u", "p")));
    }

    private static class CountingAuthProvider implements AuthProvider {
        private final AuthResult result;
        private final AtomicInteger syncCalls = new AtomicInteger();
        private final AtomicInteger asyncCalls = new AtomicInteger();

        private CountingAuthProvider(AuthResult result) {
            this.result = result;
        }

        @Override
        public AuthResult authenticateResult(AuthRequest request) {
            syncCalls.incrementAndGet();
            return result;
        }

        @Override
        public CompletableFuture<AuthResult> authenticateAsync(AuthRequest request) {
            asyncCalls.incrementAndGet();
            return CompletableFuture.completedFuture(result);
        }
    }
}
