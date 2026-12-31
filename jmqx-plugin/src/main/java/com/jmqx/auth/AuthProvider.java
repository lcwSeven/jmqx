package com.jmqx.auth;

import com.jmqx.protocol.AuthResult;

import java.util.concurrent.CompletableFuture;

/**
 * @author liucaiwen
 * @date 2026/4/4
 */
public interface AuthProvider {
    AuthResult authenticateResult(AuthRequest request);

    /**
     * Non-blocking fast-path authentication suitable for running directly on the I/O thread.
     * Returns {@code null} when authentication may perform I/O or heavy work and must be offloaded.
     */
    default AuthResult tryAuthenticateFast(AuthRequest request) {
        return null;
    }

    default CompletableFuture<AuthResult> authenticateAsync(AuthRequest request) {
        return CompletableFuture.completedFuture(authenticateResult(request));
    }

    default void evictCache(String clientId, String username) {
    }

    default void close() {
    }
}
