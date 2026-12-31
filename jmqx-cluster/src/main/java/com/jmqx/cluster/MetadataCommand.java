package com.jmqx.cluster;

/**
 * Metadata write command model.
 * REPLICANT nodes wrap metadata operations such as subscription routing into this command and send it to CORE.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public record MetadataCommand(
    String namespace,
    String operation,
    String key,
    String value,
    String sourceNodeId
) {
}
