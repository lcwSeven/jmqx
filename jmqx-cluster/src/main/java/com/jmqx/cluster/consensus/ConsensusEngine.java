/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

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

    default ConsensusSnapshotMetrics snapshotMetrics() {
        return ConsensusSnapshotMetrics.EMPTY;
    }
}
