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
 * @date 2026/4/5
 */
public class ReloadableAuthProvider implements AuthProvider {
    private volatile AuthProvider delegate;

    public ReloadableAuthProvider(AuthProvider delegate) {
        this.delegate = normalizeDelegate(delegate);
    }

    public void setDelegate(AuthProvider delegate) {
        AuthProvider previous = this.delegate;
        this.delegate = normalizeDelegate(delegate);
        if (previous != null && previous != this.delegate) {
            previous.close();
        }
    }

    @Override
    public AuthResult authenticateResult(AuthRequest request) {
        return delegate.authenticateResult(request);
    }

    @Override
    public AuthResult tryAuthenticateFast(AuthRequest request) {
        return delegate.tryAuthenticateFast(request);
    }

    @Override
    public CompletableFuture<AuthResult> authenticateAsync(AuthRequest request) {
        return delegate.authenticateAsync(request);
    }

    @Override
    public void evictCache(String clientId, String username) {
        delegate.evictCache(clientId, username);
    }

    @Override
    public void close() {
        AuthProvider current = this.delegate;
        this.delegate = new AllowAllAuthProvider();
        if (current != null) {
            current.close();
        }
    }

    private static AuthProvider normalizeDelegate(AuthProvider delegate) {
        if (delegate == null) {
            return new AllowAllAuthProvider();
        }
        return delegate;
    }
}
