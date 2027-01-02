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

package com.jmqx.cluster.membership;

import java.net.InetAddress;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Cluster seed node discoverer.
 * Supports both static {@code host:port} and Kubernetes Headless Service DNS format {@code dns://service.ns.svc.cluster.local:7800}.
 */
public final class ClusterSeedDiscovery {
    private static final Logger LOG = Logger.getLogger(ClusterSeedDiscovery.class.getName());
    private static final String DNS_PREFIX = "dns://";

    private ClusterSeedDiscovery() {
    }

    public static Set<String> resolveSeeds(Collection<String> configuredSeeds) {
        Set<String> resolved = new LinkedHashSet<>();
        if (configuredSeeds == null || configuredSeeds.isEmpty()) {
            return resolved;
        }
        for (String raw : configuredSeeds) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String trimmed = raw.trim();
            if (trimmed.regionMatches(true, 0, DNS_PREFIX, 0, DNS_PREFIX.length())) {
                resolveDnsEntry(trimmed.substring(DNS_PREFIX.length()), resolved);
            } else {
                resolved.add(trimmed);
            }
        }
        return resolved;
    }

    private static void resolveDnsEntry(String hostPort, Set<String> out) {
        int colon = hostPort.lastIndexOf(':');
        if (colon <= 0 || colon >= hostPort.length() - 1) {
            LOG.warning("[CLUSTER][DISCOVERY] invalid dns seed entry: " + hostPort);
            return;
        }
        String host = hostPort.substring(0, colon).trim();
        String port = hostPort.substring(colon + 1).trim();
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (address != null && address.getHostAddress() != null) {
                    out.add(address.getHostAddress() + ":" + port);
                }
            }
        } catch (Exception exception) {
            LOG.warning("[CLUSTER][DISCOVERY] dns resolve failed host=" + host + ", error=" + exception.getMessage());
        }
    }
}
