package com.jmqx.acl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AclAuthorizerFactoryTest {
    @Test
    void shouldFallbackToAllowAllWhenChainIsEmpty() {
        AclProperties properties = new AclProperties();
        properties.setChain("");
        properties.setCacheMillis(0);

        AclAuthorizer authorizer = AclAuthorizerFactory.create(properties);
        AclDecision decision = authorizer.authorize(new AclRequest("client-1", "user", "sensor/temp", AclAction.SUBSCRIBE));

        assertEquals(AclDecision.ALLOW, decision);
    }

    @Test
    void shouldFailFastWhenChainContainsAnUnknownProvider() {
        AclProperties properties = new AclProperties();
        properties.setChain("file, unknown-provider");
        properties.setDefaultAllow(false);
        properties.setCacheMillis(0);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> AclAuthorizerFactory.create(properties));
        assertTrue(error.getMessage().contains("unknown-provider"), error.getMessage());
    }

    @Test
    void shouldWrapDelegateWithCacheWhenEnabled() {
        AclProperties properties = new AclProperties();
        properties.setChain("");
        properties.setCacheMillis(1_000);

        AclAuthorizer authorizer = AclAuthorizerFactory.create(properties);

        assertInstanceOf(CachedAclAuthorizer.class, authorizer);
    }
}
