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
