package com.jmqx.acl;

import java.util.concurrent.CompletableFuture;

/**
 * @author liucaiwen
 * @date 2026/4/4
 */
public interface AclAuthorizer {
    AclDecision authorize(AclRequest request);

    /**
     * Non-blocking fast-path authorization suitable for running directly on the I/O thread.
     * Returns {@code null} when authorization may perform I/O and must be offloaded.
     */
    default AclDecision tryAuthorizeFast(AclRequest request) {
        return null;
    }

    default CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
        return CompletableFuture.completedFuture(authorize(request));
    }

    default boolean isAllowed(AclRequest request) {
        return authorize(request) == AclDecision.ALLOW;
    }

    default void close() {
    }
}
