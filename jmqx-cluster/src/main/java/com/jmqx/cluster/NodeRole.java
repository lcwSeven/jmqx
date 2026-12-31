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
