package com.jmqx.protocol;

import java.util.concurrent.CompletableFuture;

/**
 * @author liucaiwen
 * @date 2026/4/2
 */
public interface ClientAuthenticator {

    AuthResult authenticateResult(String clientId, String username, String password);

    /**
     * Non-blocking fast-path authentication suitable for running directly on the I/O thread.
     * Returns {@code null} when authentication may perform I/O or heavy work and must be offloaded.
     */
    default AuthResult tryAuthenticateFast(String clientId, String username, String password) {
        return null;
    }

    default CompletableFuture<AuthResult> authenticateAsync(String clientId, String username, String password) {
        return CompletableFuture.completedFuture(authenticateResult(clientId, username, password));
    }

    default void evictCache(String clientId, String username) {
    }

}
