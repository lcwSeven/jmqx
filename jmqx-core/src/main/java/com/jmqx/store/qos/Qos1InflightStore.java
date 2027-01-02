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

/**
 * QoS 1 outbound inflight store interface.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public interface Qos1InflightStore extends AutoCloseable {
    Qos1InflightStore NOOP = new Qos1InflightStore() {
        @Override
        public void save(String clientId, Qos1InflightMessage message) {
        }

        @Override
        public void remove(String clientId, int packetId) {
        }

        @Override
        public void removeClient(String clientId) {
        }

        @Override
        public List<Qos1InflightMessage> listByClient(String clientId) {
            return Collections.emptyList();
        }

        @Override
        public int maxPacketId(String clientId) {
            return 0;
        }
    };

    void save(String clientId, Qos1InflightMessage message);

    void remove(String clientId, int packetId);

    void removeClient(String clientId);

    List<Qos1InflightMessage> listByClient(String clientId);

    int maxPacketId(String clientId);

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
