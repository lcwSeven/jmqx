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

package com.jmqx.cluster;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Static role provider backed by local configuration.
 * Suitable for single-process deployments and basic cluster scenarios.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public record StaticClusterRoleProvider(NodeRole role,
                                        String nodeId,
                                        Set<String> coreEndpoints) implements ClusterRoleProvider {

    public StaticClusterRoleProvider(NodeRole role, String nodeId, Set<String> coreEndpoints) {
        this.role = role == null ? NodeRole.REPLICANT : role;
        this.nodeId = (nodeId == null || nodeId.isBlank()) ? "node-1" : nodeId;
        this.coreEndpoints = coreEndpoints == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(coreEndpoints));
    }
}
