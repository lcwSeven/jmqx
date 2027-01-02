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

/**
 * Cluster node role definition.
 * CORE handles strongly consistent metadata writes;
 * REPLICANT handles client connections and maintains a local read-only replica.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public enum NodeRole {
    CORE,
    REPLICANT;

    public static NodeRole from(String raw, NodeRole defaultRole) {
        if (raw == null || raw.isBlank()) {
            return defaultRole;
        }
        for (NodeRole value : values()) {
            if (value.name().equalsIgnoreCase(raw)) {
                return value;
            }
        }
        return defaultRole;
    }
}
