package com.jmqx.cluster.consensus;

import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Multi-Raft consensus shard router.
 * Falls back to single Raft group mode when {@code routeShards <= 0 && sessionShards <= 0} for backward compatibility with legacy deployments.
 */
public final class ConsensusShardRouter {
    private final String baseGroupId;
    private final int routeShards;
    private final int sessionShards;
    private final boolean multiRaft;
    private final String controlGroupId;
    private final List<String> allGroupIds;

    public ConsensusShardRouter(String baseGroupId, int routeShards, int sessionShards) {
        this.baseGroupId = (baseGroupId == null || baseGroupId.isBlank()) ? "jmqx-metadata" : baseGroupId.trim();
        this.routeShards = Math.max(0, routeShards);
        this.sessionShards = Math.max(0, sessionShards);
        this.multiRaft = this.routeShards > 0 || this.sessionShards > 0;
        if (!this.multiRaft) {
            this.controlGroupId = this.baseGroupId;
            this.allGroupIds = List.of(this.baseGroupId);
        } else {
            this.controlGroupId = this.baseGroupId + "-control";
            List<String> groups = new ArrayList<>(1 + this.routeShards + this.sessionShards);
            groups.add(this.controlGroupId);
            for (int i = 0; i < this.routeShards; i++) {
                groups.add(this.baseGroupId + "-route-" + i);
            }
            for (int i = 0; i < this.sessionShards; i++) {
                groups.add(this.baseGroupId + "-session-" + i);
            }
            this.allGroupIds = Collections.unmodifiableList(groups);
        }
    }

    public String baseGroupId() {
        return baseGroupId;
    }

    public int routeShards() {
        return routeShards;
    }

    public int sessionShards() {
        return sessionShards;
    }

    public boolean isMultiRaft() {
        return multiRaft;
    }

    public String controlGroupId() {
        return controlGroupId;
    }

    public List<String> allGroupIds() {
        return allGroupIds;
    }

    public static ConsensusShardDomain domainFor(MetadataCommand command) {
        if (command == null || command.namespace() == null) {
            return ConsensusShardDomain.CONTROL;
        }
        String ns = command.namespace();
        if (ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE.equals(ns)
                || ClusterMetadataCommandApplier.RETAINED_NAMESPACE.equals(ns)) {
            return ConsensusShardDomain.ROUTE;
        }
        if (ClusterMetadataCommandApplier.SESSION_NAMESPACE.equals(ns)) {
            return ConsensusShardDomain.SESSION;
        }
        return ConsensusShardDomain.CONTROL;
    }

    public String routeGroupId(MetadataCommand command) {
        if (!multiRaft || command == null) {
            return controlGroupId;
        }
        ConsensusShardDomain domain = domainFor(command);
        if (domain == ConsensusShardDomain.ROUTE && routeShards > 0) {
            return baseGroupId + "-route-" + shardIndex(command.key(), routeShards);
        }
        if (domain == ConsensusShardDomain.SESSION && sessionShards > 0) {
            return baseGroupId + "-session-" + shardIndex(command.key(), sessionShards);
        }
        return controlGroupId;
    }

    public static int shardIndex(String key, int shardCount) {
        if (shardCount <= 1 || key == null || key.isEmpty()) {
            return 0;
        }
        return (key.hashCode() & 0x7FFFFFFF) % shardCount;
    }
}
