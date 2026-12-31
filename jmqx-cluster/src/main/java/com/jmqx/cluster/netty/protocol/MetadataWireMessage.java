package com.jmqx.cluster.netty.protocol;

import com.jmqx.cluster.MetadataCommand;

import java.util.List;

/**
 * Generic network-layer message model for metadata.
 * Concrete business semantics are distinguished by type, with fields used as needed.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public record MetadataWireMessage(
    byte type,
    long requestId,
    MetadataCommand command,
    long logIndex,
    long lastAppliedLogIndex,
    String nodeId,
    boolean success,
    String leaderEndpoint,
    String errorMessage,
    List<MetadataCommand> commands
) {
    public MetadataWireMessage(
        byte type,
        long requestId,
        MetadataCommand command,
        long logIndex,
        long lastAppliedLogIndex,
        String nodeId,
        boolean success,
        String leaderEndpoint,
        String errorMessage
    ) {
        this(type, requestId, command, logIndex, lastAppliedLogIndex, nodeId, success, leaderEndpoint, errorMessage, null);
    }

    public static MetadataWireMessage submitBatchRequest(long requestId, List<MetadataCommand> commands) {
        return new MetadataWireMessage(
            MetadataMessageType.SUBMIT_BATCH_REQUEST,
            requestId,
            null,
            0L,
            0L,
            null,
            true,
            null,
            null,
            commands
        );
    }
}
