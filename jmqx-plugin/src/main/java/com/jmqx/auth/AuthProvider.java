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
