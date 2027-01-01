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
