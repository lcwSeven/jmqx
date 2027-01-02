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

package com.jmqx.cluster.netty;

import java.util.Objects;

/**
 * Cluster node endpoint address model.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public record ClusterEndpoint(String host, int port) {
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ClusterEndpoint that)) {
            return false;
        }
        return port == that.port && Objects.equals(host, that.host);
    }

    @Override
    public int hashCode() {
        return Objects.hash(host, port);
    }

    public static ClusterEndpoint parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        int idx = value.lastIndexOf(':');
        if (idx <= 0 || idx >= value.length() - 1) {
            return null;
        }
        try {
            String host = value.substring(0, idx);
            int port = Integer.parseInt(value.substring(idx + 1));
            if (port <= 0) {
                return null;
            }
            return new ClusterEndpoint(host, port);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

}
