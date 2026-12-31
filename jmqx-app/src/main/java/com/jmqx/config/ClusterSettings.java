package com.jmqx.config;

import java.util.Map;

/**
 * Cluster configuration settings (including Multi-Raft sharding, striped transport, and dynamic membership discovery parameters).
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record ClusterSettings(
        String coreBindHost,
        int coreBindPort,
        int clusterRequestTimeoutMs,
        int clusterReplayMaxEvents,
        int clusterReconnectBackoffMs,
        int clusterAckBatchSize,
        int clusterAckFlushIntervalMs,
        int clusterReplicantMaxInFlightEvents,
        int clusterReplicantPushBatchSize,
        int clusterNodeDownCleanupDelayMs,
        String clusterMessageBindHost,
        int clusterMessageBindPort,
        Map<String, String> clusterNodeEndpoints,
        String raftGroupId,
        String raftServerId,
        String raftInitialConf,
        String raftDataPath,
        int raftElectionTimeoutMs,
        int raftSnapshotIntervalSecs,
        int raftRouteShards,
        int raftSessionShards,
        int clusterMessageStripesPerPeer,
        String clusterMessageAdvertiseEndpoint,
        boolean membershipEnabled,
        int membershipHeartbeatIntervalMs,
        int membershipLeaseTtlMs
) {
    public ClusterSettings(
            String coreBindHost,
            int coreBindPort,
            int clusterRequestTimeoutMs,
            int clusterReplayMaxEvents,
            int clusterReconnectBackoffMs,
            int clusterAckBatchSize,
            int clusterAckFlushIntervalMs,
            int clusterReplicantMaxInFlightEvents,
            int clusterReplicantPushBatchSize,
            int clusterNodeDownCleanupDelayMs,
            String clusterMessageBindHost,
            int clusterMessageBindPort,
            Map<String, String> clusterNodeEndpoints,
            String raftGroupId,
            String raftServerId,
            String raftInitialConf,
            String raftDataPath,
            int raftElectionTimeoutMs,
            int raftSnapshotIntervalSecs
    ) {
        this(
                coreBindHost,
                coreBindPort,
                clusterRequestTimeoutMs,
                clusterReplayMaxEvents,
                clusterReconnectBackoffMs,
                clusterAckBatchSize,
                clusterAckFlushIntervalMs,
                clusterReplicantMaxInFlightEvents,
                clusterReplicantPushBatchSize,
                clusterNodeDownCleanupDelayMs,
                clusterMessageBindHost,
                clusterMessageBindPort,
                clusterNodeEndpoints,
                raftGroupId,
                raftServerId,
                raftInitialConf,
                raftDataPath,
                raftElectionTimeoutMs,
                raftSnapshotIntervalSecs,
                4,
                4,
                2,
                "",
                true,
                5000,
                15000
        );
    }
}
