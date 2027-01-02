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

package com.jmqx.broker.ratelimit;

/**
 * Broker rate-limit configuration snapshot.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record BrokerRateLimitConfig(
        boolean publishClientIdEnabled,
        int publishClientIdPerSecond,
        boolean publishIpEnabled,
        int publishIpPerSecond,
        String publishStrategy,
        boolean connectEnabled,
        int connectGlobalPerSecond,
        int connectIpPerSecond,
        String connectStrategy,
        int cleanupIntervalSeconds,
        int idleSeconds
) {
    public static BrokerRateLimitConfig of(
            boolean publishClientIdEnabled,
            int publishClientIdPerSecond,
            boolean publishIpEnabled,
            int publishIpPerSecond,
            String publishStrategy,
            boolean connectEnabled,
            int connectGlobalPerSecond,
            int connectIpPerSecond,
            String connectStrategy,
            int cleanupIntervalSeconds,
            int idleSeconds
    ) {
        return new BrokerRateLimitConfig(
                publishClientIdEnabled,
                publishClientIdPerSecond,
                publishIpEnabled,
                publishIpPerSecond,
                publishStrategy,
                connectEnabled,
                connectGlobalPerSecond,
                connectIpPerSecond,
                connectStrategy,
                cleanupIntervalSeconds,
                idleSeconds
        );
    }
}
