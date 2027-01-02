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

package com.jmqx.admin;

import com.jmqx.broker.core.SecurityPipelineMetrics;

import java.util.List;
import java.util.function.Supplier;

/**
 * Admin console data reporter.
 *
 * @author liucaiwen
 * @since 2026-04-10
 */
public interface AdminReporter {

    AdminReporter NOOP = new AdminReporter() {
    };

    default void upsertClientSession(String clientId,
                                     String nodeId,
                                     String clientIp,
                                     int keepAliveSeconds,
                                     String connectionType,
                                     String username,
                                     long connectedAtEpochMs) {
    }

    default void removeClientSession(String clientId) {
    }

    default void upsertClientSubscriptions(String clientId, List<String> topics) {
    }

    default void upsertNodeMetrics(String nodeId, String nodeIp, long inboundBytes, long outboundBytes, int connectedClients, long reportTime) {
    }

    default void setSecurityMetricsSupplier(Supplier<SecurityPipelineMetrics.Snapshot> supplier) {
    }

    default void shutdown() {
    }
}
