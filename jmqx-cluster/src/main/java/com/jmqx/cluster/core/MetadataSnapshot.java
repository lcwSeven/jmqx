package com.jmqx.cluster.core;

import com.jmqx.cluster.MetadataCommand;

import java.util.Collections;
import java.util.List;

/**
 * Metadata snapshot model.
 * Used to perform a full rebuild when a REPLICANT falls too far behind.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public record MetadataSnapshot(long baseLogIndex, List<MetadataCommand> commands) {
    public MetadataSnapshot {
        commands = commands == null ? Collections.emptyList() : List.copyOf(commands);
    }
}
