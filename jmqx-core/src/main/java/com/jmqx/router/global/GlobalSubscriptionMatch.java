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

package com.jmqx.router.global;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * Global route match result.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public record GlobalSubscriptionMatch(Set<String> normalNodes,
                                      Map<String, Set<String>> sharedGroupToNodes) {

    public GlobalSubscriptionMatch(Set<String> normalNodes, Map<String, Set<String>> sharedGroupToNodes) {
        this.normalNodes = normalNodes == null ? Collections.emptySet() : normalNodes;
        this.sharedGroupToNodes = sharedGroupToNodes == null ? Collections.emptyMap() : sharedGroupToNodes;
    }
}
