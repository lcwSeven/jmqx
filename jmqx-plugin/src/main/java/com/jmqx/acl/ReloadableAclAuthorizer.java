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

import java.util.concurrent.CompletableFuture;

/**
 * @author liucaiwen
 * @date 2026/4/5
 */
public class ReloadableAclAuthorizer implements AclAuthorizer {
    private volatile AclAuthorizer delegate;

    public ReloadableAclAuthorizer(AclAuthorizer delegate) {
        this.delegate = normalizeDelegate(delegate);
    }

    public void setDelegate(AclAuthorizer delegate) {
        AclAuthorizer previous = this.delegate;
        this.delegate = normalizeDelegate(delegate);
        if (previous != null && previous != this.delegate) {
            previous.close();
        }
    }

    @Override
    public AclDecision authorize(AclRequest request) {
        return delegate.authorize(request);
    }

    @Override
    public AclDecision tryAuthorizeFast(AclRequest request) {
        return delegate.tryAuthorizeFast(request);
    }

    @Override
    public CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
        return delegate.authorizeAsync(request);
    }

    @Override
    public void close() {
        AclAuthorizer current = this.delegate;
        this.delegate = new AllowAllAclAuthorizer();
        if (current != null) {
            current.close();
        }
    }

    private static AclAuthorizer normalizeDelegate(AclAuthorizer delegate) {
        if (delegate == null) {
            return new AllowAllAclAuthorizer();
        }
        return delegate;
    }
}
