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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * @author liucaiwen
 * @date 2026/4/14
 */
public class ChainedAclAuthorizer implements AclAuthorizer {
    private final List<AclAuthorizer> chain;
    private final boolean defaultAllow;

    public ChainedAclAuthorizer(List<AclAuthorizer> chain, boolean defaultAllow) {
        this.chain = chain == null ? new ArrayList<>() : new ArrayList<>(chain);
        this.defaultAllow = defaultAllow;
    }

    @Override
    public AclDecision authorize(AclRequest request) {
        for (AclAuthorizer authorizer : chain) {
            AclDecision decision = authorizeBySingleAuthorizer(authorizer, request);
            if (decision == AclDecision.ALLOW || decision == AclDecision.DENY) {
                return decision;
            }
        }
        return defaultAllow ? AclDecision.ALLOW : AclDecision.DENY;
    }

    @Override
    public AclDecision tryAuthorizeFast(AclRequest request) {
        for (AclAuthorizer authorizer : chain) {
            if (authorizer == null) {
                continue;
            }
            AclDecision decision = authorizer.tryAuthorizeFast(request);
            if (decision == null) {
                return null;
            }
            if (decision == AclDecision.ALLOW || decision == AclDecision.DENY) {
                return decision;
            }
        }
        return defaultAllow ? AclDecision.ALLOW : AclDecision.DENY;
    }

    @Override
    public CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
        CompletableFuture<AclDecision> future = new CompletableFuture<>();
        authorizeAsync(request, 0, future);
        return future;
    }

    /** The chain owns its delegates (Redis pools, HTTP clients): closing it releases them. */
    @Override
    public void close() {
        for (AclAuthorizer authorizer : chain) {
            if (authorizer == null) {
                continue;
            }
            try {
                authorizer.close();
            } catch (Exception ignored) {
                // keep closing the rest of the chain
            }
        }
    }

    private AclDecision authorizeBySingleAuthorizer(AclAuthorizer authorizer, AclRequest request) {
        if (authorizer == null) {
            return AclDecision.NOT_FOUND;
        }
        return authorizer.authorize(request);
    }

    private void authorizeAsync(AclRequest request, int index, CompletableFuture<AclDecision> future) {
        if (index >= chain.size()) {
            future.complete(defaultAllow ? AclDecision.ALLOW : AclDecision.DENY);
            return;
        }
        AclAuthorizer authorizer = chain.get(index);
        if (authorizer == null) {
            authorizeAsync(request, index + 1, future);
            return;
        }
        authorizer.authorizeAsync(request).whenComplete((decision, error) -> {
            if (error != null) {
                future.completeExceptionally(error);
                return;
            }
            if (decision == AclDecision.ALLOW || decision == AclDecision.DENY) {
                future.complete(decision);
                return;
            }
            authorizeAsync(request, index + 1, future);
        });
    }
}
