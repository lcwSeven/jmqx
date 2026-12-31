package com.jmqx.acl;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CachedAclAuthorizerTest {
    @Test
    void shouldReturnFastDecisionOnCacheHitAndFastDelegate() {
        CountingAclAuthorizer blockingDelegate = new CountingAclAuthorizer(AclDecision.ALLOW);
        CachedAclAuthorizer cachedBlocking = new CachedAclAuthorizer(blockingDelegate, 5_000);
        AclRequest request = new AclRequest("client-1", "user-1", "sensors/temp", AclAction.PUBLISH);

        assertNull(cachedBlocking.tryAuthorizeFast(request));
        assertEquals(0, blockingDelegate.calls.get());

        AclDecision loaded = cachedBlocking.authorizeAsync(request).join();
        assertEquals(AclDecision.ALLOW, loaded);
        assertEquals(AclDecision.ALLOW, cachedBlocking.tryAuthorizeFast(request));
        assertEquals(1, blockingDelegate.calls.get());

        CachedAclAuthorizer cachedAllowAll = new CachedAclAuthorizer(new AllowAllAclAuthorizer(), 5_000);
        assertEquals(AclDecision.ALLOW, cachedAllowAll.tryAuthorizeFast(request));
    }

    @Test
    void shouldExpireCachedAclEntriesAfterTtl() throws Exception {
        CountingAclAuthorizer delegate = new CountingAclAuthorizer(AclDecision.ALLOW);
        CachedAclAuthorizer cached = new CachedAclAuthorizer(delegate, 80, 100);
        AclRequest request = new AclRequest("c1", "u1", "t/1", AclAction.PUBLISH);

        assertEquals(AclDecision.ALLOW, cached.authorize(request));
        assertEquals(AclDecision.ALLOW, cached.authorize(request));
        assertEquals(1, delegate.calls.get());

        Thread.sleep(120L);
        assertEquals(AclDecision.ALLOW, cached.authorize(request));
        assertEquals(2, delegate.calls.get());
    }

    private static final class CountingAclAuthorizer implements AclAuthorizer {
        private final AclDecision decision;
        private final AtomicInteger calls = new AtomicInteger();

        private CountingAclAuthorizer(AclDecision decision) {
            this.decision = decision;
        }

        @Override
        public AclDecision authorize(AclRequest request) {
            calls.incrementAndGet();
            return decision;
        }
    }
}
