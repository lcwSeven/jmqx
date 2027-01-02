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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthProviderFactoryTest {
    @Test
    void shouldFallbackToAllowAllWhenChainIsEmpty() {
        AuthProperties properties = new AuthProperties();
        properties.setChain("");
        properties.setCacheMillis(0);

        AuthProvider provider = AuthProviderFactory.create(properties);
        AuthResult result = provider.authenticateResult(new AuthRequest("client-1", "user", "password"));

        assertEquals(AuthDecision.ALLOW, result.decision());
    }

    @Test
    void shouldFailFastWhenChainContainsAnUnknownProvider() {
        AuthProperties properties = new AuthProperties();
        properties.setChain("built_in_database, unknown-provider");
        properties.setCacheMillis(0);

        // A typo in the chain must not silently turn into "everybody is authenticated".
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> AuthProviderFactory.create(properties));
        assertTrue(error.getMessage().contains("unknown-provider"), error.getMessage());
    }

    @Test
    void shouldFailFastWhenChainContainsOnlyUnknownProviders() {
        AuthProperties properties = new AuthProperties();
        properties.setChain("unknown-provider");
        properties.setCacheMillis(0);

        assertThrows(IllegalArgumentException.class, () -> AuthProviderFactory.create(properties));
    }

    @Test
    void shouldWrapDelegateWithCacheWhenEnabled() {
        AuthProperties properties = new AuthProperties();
        properties.setChain("");
        properties.setCacheMillis(1_000);

        AuthProvider provider = AuthProviderFactory.create(properties);

        assertInstanceOf(CachedAuthProvider.class, provider);
    }
}
