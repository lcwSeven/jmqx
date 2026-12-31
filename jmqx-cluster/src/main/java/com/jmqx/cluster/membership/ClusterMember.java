package com.jmqx.cluster.membership;

import com.jmqx.cluster.NodeRole;

/**
 * Dynamic cluster member lease record.
 */
public record ClusterMember(
    String nodeId,
    NodeRole role,
    String messageEndpoint,
    String rpcEndpoint,
    boolean draining,
    long updatedAtMs,
    long leaseExpireAtMs
) {
    public boolean isExpired(long nowMs) {
        return leaseExpireAtMs > 0L && nowMs >= leaseExpireAtMs;
    }

    public String encodeValue() {
        return (role == null ? NodeRole.CORE : role).name()
            + "|" + safe(messageEndpoint)
            + "|" + safe(rpcEndpoint)
            + "|" + (draining ? "1" : "0")
            + "|" + updatedAtMs
            + "|" + leaseExpireAtMs;
    }

    public static ClusterMember decodeValue(String nodeId, String raw) {
        if (nodeId == null || nodeId.isBlank() || raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = raw.split("\\|", -1);
        if (parts.length < 6) {
            return null;
        }
        NodeRole role = NodeRole.from(parts[0], NodeRole.CORE);
        String msgEndpoint = emptyToNull(parts[1]);
        String rpcEndpoint = emptyToNull(parts[2]);
        boolean draining = "1".equals(parts[3]) || "true".equalsIgnoreCase(parts[3]);
        long updatedAtMs = parseLong(parts[4], 0L);
        long leaseExpireAtMs = parseLong(parts[5], 0L);
        return new ClusterMember(nodeId.trim(), role, msgEndpoint, rpcEndpoint, draining, updatedAtMs, leaseExpireAtMs);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim().replace("|", "");
    }

    private static String emptyToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private static long parseLong(String value, long defaultValue) {
        try {
            return Long.parseLong(value.trim());
        } catch (Exception ignored) {
            return defaultValue;
        }
    }
}
