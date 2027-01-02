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

package com.jmqx.broker.core;

/**
 * Shared subscription delivery target:
 * 1. localClientId non-null: deliver to a local client;
 * 2. remoteNodeId non-null: forward to a remote node.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record SharedDeliveryTarget(String localClientId, String remoteNodeId) {
    public static SharedDeliveryTarget local(String localClientId) {
        return new SharedDeliveryTarget(localClientId, null);
    }

    public static SharedDeliveryTarget remote(String remoteNodeId) {
        return new SharedDeliveryTarget(null, remoteNodeId);
    }
}
