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

package com.jmqx.store.qos;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * QoS 2 inflight store interface (covers both inbound and outbound states).
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public interface Qos2InflightStore extends AutoCloseable {
    Qos2InflightStore NOOP = new Qos2InflightStore() {
        @Override
        public void saveOutbound(String clientId, Qos2OutboundInflightMessage message) {
        }

        @Override
        public void removeOutbound(String clientId, int packetId) {
        }

        @Override
        public void removeOutboundClient(String clientId) {
        }

        @Override
        public List<Qos2OutboundInflightMessage> listOutbound(String clientId) {
            return Collections.emptyList();
        }

        @Override
        public int maxOutboundPacketId(String clientId) {
            return 0;
        }

        @Override
        public void saveInbound(String clientId, Qos2InboundInflightMessage message) {
        }

        @Override
        public void removeInbound(String clientId, int packetId) {
        }

        @Override
        public void removeInboundClient(String clientId) {
        }

        @Override
        public Optional<Qos2InboundInflightMessage> getInbound(String clientId, int packetId) {
            return Optional.empty();
        }

        @Override
        public List<Qos2InboundInflightMessage> listInbound(String clientId) {
            return Collections.emptyList();
        }
    };

    void saveOutbound(String clientId, Qos2OutboundInflightMessage message);

    void removeOutbound(String clientId, int packetId);

    void removeOutboundClient(String clientId);

    List<Qos2OutboundInflightMessage> listOutbound(String clientId);

    int maxOutboundPacketId(String clientId);

    void saveInbound(String clientId, Qos2InboundInflightMessage message);

    void removeInbound(String clientId, int packetId);

    void removeInboundClient(String clientId);

    Optional<Qos2InboundInflightMessage> getInbound(String clientId, int packetId);

    List<Qos2InboundInflightMessage> listInbound(String clientId);

    /**
     * Runs {@code task} once every write submitted for {@code clientId} before the call has been
     * executed. Synchronous stores have no pending writes and run it at once.
     */
    default void runAfterPendingWrites(String clientId, Runnable task) {
        task.run();
    }

    @Override
    default void close() {
    }
}
