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
