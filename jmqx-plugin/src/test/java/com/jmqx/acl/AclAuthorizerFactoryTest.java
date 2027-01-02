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
