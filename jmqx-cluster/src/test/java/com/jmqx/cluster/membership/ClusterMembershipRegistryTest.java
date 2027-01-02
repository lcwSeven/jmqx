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

import com.jmqx.cluster.NodeRole;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClusterMembershipRegistryTest {

    @Test
    void shouldEncodeDecodeUpsertAndEvictExpiredMembersWithListeners() {
        ClusterMembershipRegistry registry = new ClusterMembershipRegistry();
        List<String> upserts = new CopyOnWriteArrayList<>();
        List<String> removals = new CopyOnWriteArrayList<>();
        registry.addListener(new ClusterMembershipRegistry.MembershipListener() {
            @Override
            public void onMemberUpsert(ClusterMember member) {
                upserts.add(member.nodeId());
            }

            @Override
            public void onMemberRemoved(String nodeId) {
                removals.add(nodeId);
            }
        });

        long now = System.currentTimeMillis();
        ClusterMember active = new ClusterMember("node-1", NodeRole.CORE, "127.0.0.1:7900", "127.0.0.1:7800", false, now, now + 10_000L);
        ClusterMember expired = new ClusterMember("node-2", NodeRole.REPLICANT, "127.0.0.1:7901", "", true, now - 20_000L, now - 1L);

        ClusterMember decoded = ClusterMember.decodeValue("node-1", active.encodeValue());
        assertNotNull(decoded);
        assertEquals(active, decoded);

        registry.upsert(active);
        registry.upsert(expired);
        assertEquals("127.0.0.1:7900", registry.messageEndpoint("node-1"));
        assertEquals(1, registry.activeMembers(now).size());

        List<String> evicted = registry.evictExpired(now);
        assertEquals(List.of("node-2"), evicted);
        assertNull(registry.get("node-2"));
        assertEquals(List.of("node-1", "node-2"), upserts);
        assertEquals(List.of("node-2"), removals);
    }

    @Test
    void shouldResolveStaticAndDnsLocalhostSeeds() {
        Set<String> seeds = ClusterSeedDiscovery.resolveSeeds(List.of("10.0.0.1:7800", "dns://localhost:7801"));
        assertTrue(seeds.contains("10.0.0.1:7800"));
        assertTrue(seeds.stream().anyMatch(s -> s.endsWith(":7801")));
    }
}
