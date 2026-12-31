package com.jmqx.cluster.consensus;

import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.cluster.MetadataLogApplier;
import com.jmqx.cluster.MetadataReplicator;

import java.util.List;

/**
 * Consensus engine SPI.
 * Decouples the upper-layer Broker from concrete consensus implementations (SOFAJRaft single-group / Multi-Raft / future pluggable implementations).
 */
public interface ConsensusEngine extends MetadataCommandGateway, MetadataReplicator {
    void registerApplier(MetadataLogApplier applier);

    List<String> groupIds();

    boolean isStarted();

    @Override
    String leaderEndpoint(MetadataCommand command);

    default String leaderEndpoint() {
        return leaderEndpoint(null);
    }
}
