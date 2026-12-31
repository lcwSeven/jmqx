package com.jmqx.cluster.consensus;

import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.cluster.MetadataLogApplier;
import com.jmqx.cluster.MetadataReplicator;

import java.util.List;

/**
 * 共识引擎 SPI。
 * 隔离上层 Broker 与具体共识实现（SOFAJRaft 单组 / Multi-Raft / 后续可替换实现）。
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
