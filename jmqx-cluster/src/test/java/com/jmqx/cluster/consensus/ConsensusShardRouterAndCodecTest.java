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

import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsensusShardRouterAndCodecTest {

    @Test
    void shouldRouteDomainsDeterministicallyAcrossMultiRaftShards() {
        ConsensusShardRouter router = new ConsensusShardRouter("jmqx", 4, 4);
        assertTrue(router.isMultiRaft());
        assertEquals(9, router.allGroupIds().size());
        assertEquals("jmqx-control", router.controlGroupId());

        MetadataCommand sub = new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "sensor/1", null, "n1");
        MetadataCommand ret = new MetadataCommand(ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "sensor/1", "1|AA==", "n1");
        MetadataCommand sess = new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "client-a", "123", "n1");
        MetadataCommand cfg = new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_SECURITY_NAMESPACE, "upsert", "default", "{}", "n1");

        assertEquals(ConsensusShardDomain.ROUTE, ConsensusShardRouter.domainFor(sub));
        assertEquals(ConsensusShardDomain.ROUTE, ConsensusShardRouter.domainFor(ret));
        assertEquals(ConsensusShardDomain.SESSION, ConsensusShardRouter.domainFor(sess));
        assertEquals(ConsensusShardDomain.CONTROL, ConsensusShardRouter.domainFor(cfg));

        assertEquals(router.routeGroupId(sub), router.routeGroupId(ret));
        assertTrue(router.routeGroupId(sub).startsWith("jmqx-route-"));
        assertTrue(router.routeGroupId(sess).startsWith("jmqx-session-"));
        assertEquals("jmqx-control", router.routeGroupId(cfg));
    }

    @Test
    void shouldFallbackToSingleGroupWhenShardCountsAreZero() {
        ConsensusShardRouter legacy = new ConsensusShardRouter("legacy-meta", 0, 0);
        assertFalse(legacy.isMultiRaft());
        assertEquals(List.of("legacy-meta"), legacy.allGroupIds());
        MetadataCommand sub = new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "t/1", null, "n1");
        assertEquals("legacy-meta", legacy.routeGroupId(sub));
    }

    @Test
    void shouldRoundTripSingleAndBatchCommands() {
        MetadataCommand c1 = new MetadataCommand("route.subscription", "register", "a/b", "g1", "node-1");
        MetadataCommand c2 = new MetadataCommand("session.client", "online", "cid-1", "999", "node-2");

        byte[] singleBytes = MetadataCommandCodec.encodeSingle(c1);
        assertEquals(List.of(c1), MetadataCommandCodec.decodeBatch(ByteBuffer.wrap(singleBytes)));

        byte[] batchBytes = MetadataCommandCodec.encodeBatch(List.of(c1, c2));
        assertEquals(List.of(c1, c2), MetadataCommandCodec.decodeBatch(ByteBuffer.wrap(batchBytes)));
    }
}
