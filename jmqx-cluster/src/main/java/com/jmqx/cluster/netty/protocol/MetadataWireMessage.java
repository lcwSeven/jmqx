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
