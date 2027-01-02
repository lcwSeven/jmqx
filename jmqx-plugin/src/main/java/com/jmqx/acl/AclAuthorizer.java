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
