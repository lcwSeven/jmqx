package com.jmqx.broker.core;

/**
 * Shared subscription delivery target:
 * 1. localClientId non-null: deliver to a local client;
 * 2. remoteNodeId non-null: forward to a remote node.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record SharedDeliveryTarget(String localClientId, String remoteNodeId) {
    public static SharedDeliveryTarget local(String localClientId) {
        return new SharedDeliveryTarget(localClientId, null);
    }

    public static SharedDeliveryTarget remote(String remoteNodeId) {
        return new SharedDeliveryTarget(null, remoteNodeId);
    }
}
