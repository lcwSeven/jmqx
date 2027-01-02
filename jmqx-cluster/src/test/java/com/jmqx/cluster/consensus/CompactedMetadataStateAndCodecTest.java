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
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactedMetadataStateAndCodecTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldCompactAllTenNamespacesAndExcludeEphemeralSessionCommands() throws Exception {
        CompactedMetadataState state = new CompactedMetadataState(3);

        // 1. route.subscription (normal + shared with special delimiter chars '|' and ':')
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "a/b", null, "node-1"
        ));
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "c|d:e", "grp|1:a", "node-1"
        ));
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "temp/topic", null, "node-2"
        ));
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "unregister", "temp/topic", null, "node-2"
        ));
        // Distinct shared group name with delimiter must NOT collide
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "e", "grp|1:a|c|d:", "node-1"
        ));

        // 2. retained.message (including > 70 KB payload to verify no 64 KB writeUTF limit)
        String largePayload = Base64.getEncoder().encodeToString("x".repeat(72_000).getBytes(StandardCharsets.UTF_8));
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "big/topic", "1|0|" + largePayload, "node-1"
        ));
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "old/topic", "0|0|YWJj", "node-1"
        ));
        state.apply(new MetadataCommand(
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "remove", "old/topic", "", "node-1"
        ));

        // 3. admin configs (security / cluster / bridge)
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_SECURITY_NAMESPACE, "upsert", "c1", "sec-v1", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_SECURITY_NAMESPACE, "upsert", "c1", "sec-v2", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_CLUSTER_NAMESPACE, "upsert", "c1", "cls-v1", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BRIDGE_NAMESPACE, "upsert", "c1", "br-v1", "node-1"));

        // 4. built-in users with clear
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "u1", "hash1", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "u2", "hash2", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "clear", "", "", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "u3", "hash3", "node-1"));

        // 5. blacklist (Base64 encoded v1 format matching AdminConfigCodec)
        String blClientA = encodeBlacklistV1("clientid", "bad-1", 100L, "node-1");
        String blClientADelete = encodeBlacklistV1("clientid", "bad-1", 200L, "node-1");
        String blIp = encodeBlacklistV1("ip", "10.0.0.9", 150L, "node-1");
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE, "upsert", "c1", blClientA, "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE, "upsert", "c1", blIp, "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE, "delete", "c1", blClientADelete, "node-1"));

        // 6. cluster.membership (1000 heartbeats across 3 nodes -> 3 compacted entries)
        for (int i = 0; i < 1000; i++) {
            String node = "node-" + (i % 3);
            state.apply(new MetadataCommand(ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "upsert", node, "hb-" + i, node));
        }

        // 7. admin.rules
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", "r1", "{\"sql\":\"s1\"}", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", "r2", "{\"sql\":\"s2\"}", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "delete", "r1", "", "node-1"));

        // 8. session.client (bounded LRU=3; kick and auth_cache_evict are excluded)
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "s1", "10", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "s2", "20", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "s3", "30", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "s1", "40", "node-1")); // refresh s1
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "s4", "50", "node-1")); // evicts s2
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "kick", "s3", "admin", "node-1"));
        state.apply(new MetadataCommand(ClusterMetadataCommandApplier.SESSION_NAMESPACE, "auth_cache_evict", "s3", "user", "node-1"));

        // 9. unknown future namespace
        state.apply(new MetadataCommand("future.ns", "put", "fk1", "fv1", "node-1"));
        state.apply(new MetadataCommand("future.ns", "put", "fk2", "fv2", "node-1"));
        state.apply(new MetadataCommand("future.ns", "delete", "fk2", "", "node-1"));

        CompactedMetadataState.SnapshotData snapshot = state.captureSnapshot();
        // 3 routes + 1 retained + 3 admin configs + 1 user + 1 blacklist + 3 members + 1 rule + 3 sessions + 1 future = 17
        assertEquals(17, snapshot.commands().size());
        assertEquals(17, state.size());

        // Verify atomic round-trip through MetadataSnapshotCodec (including > 70 KB retained payload)
        MetadataSnapshotCodec.writeAtomic(tempDir, snapshot);
        Path file = tempDir.resolve(MetadataSnapshotCodec.SNAPSHOT_FILE_NAME);
        assertTrue(Files.exists(file));
        assertFalse(Files.exists(tempDir.resolve(MetadataSnapshotCodec.SNAPSHOT_FILE_NAME + ".tmp")));

        CompactedMetadataState.SnapshotData loaded = MetadataSnapshotCodec.readVerified(file);
        assertEquals(snapshot.appliedCommandCount(), loaded.appliedCommandCount());
        assertEquals(snapshot.commands(), loaded.commands());

        Set<String> sessionKeys = loaded.commands().stream()
            .filter(c -> ClusterMetadataCommandApplier.SESSION_NAMESPACE.equals(c.namespace()))
            .map(c -> c.operation() + ":" + c.key())
            .collect(Collectors.toSet());
        assertEquals(Set.of("online:s1", "online:s3", "online:s4"), sessionKeys);

        assertTrue(loaded.commands().stream().anyMatch(c ->
            ClusterMetadataCommandApplier.ADMIN_SECURITY_NAMESPACE.equals(c.namespace()) && "sec-v2".equals(c.value())));
        assertTrue(loaded.commands().stream().anyMatch(c ->
            ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE.equals(c.namespace()) && "u3".equals(c.key())));
        assertTrue(loaded.commands().stream().anyMatch(c ->
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE.equals(c.namespace()) && c.value().length() > 70_000));
    }

    @Test
    void shouldEmitCompensatingDeletesWhenReplacingStateFromSnapshot() throws Exception {
        CompactedMetadataState local = new CompactedMetadataState();
        String staleBlacklist = encodeBlacklistV1("clientid", "stale-c", 10L, "node-1");
        local.apply(new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "stale/t", null, "node-1"));
        local.apply(new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "keep/t", null, "node-1"));
        local.apply(new MetadataCommand(ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "ret/stale", "0|0|AA==", "node-1"));
        local.apply(new MetadataCommand(ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "upsert", "node-old", "m1", "node-old"));
        local.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", "rule-stale", "{}", "node-1"));
        local.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "user-stale", "h", "node-1"));
        local.apply(new MetadataCommand(ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE, "upsert", "c1", staleBlacklist, "node-1"));

        CompactedMetadataState.SnapshotData incoming = new CompactedMetadataState.SnapshotData(
            42L,
            List.of(
                new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "keep/t", null, "node-1"),
                new MetadataCommand(ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "new/t", null, "node-2")
            )
        );

        List<MetadataCommand> replay = local.replaceFromSnapshot(incoming);
        assertEquals(42L, local.appliedCommandCount());
        assertEquals(2, local.size());

        // All 6 stale entries must produce compensating deletions before live entries
        assertTrue(replay.stream().anyMatch(c -> "route.subscription".equals(c.namespace()) && "unregister".equals(c.operation()) && "stale/t".equals(c.key())));
        assertTrue(replay.stream().anyMatch(c -> "retained.message".equals(c.namespace()) && "remove".equals(c.operation()) && "ret/stale".equals(c.key())));
        assertTrue(replay.stream().anyMatch(c -> "cluster.membership".equals(c.namespace()) && "remove".equals(c.operation()) && "node-old".equals(c.key())));
        assertTrue(replay.stream().anyMatch(c -> "admin.rules".equals(c.namespace()) && "delete".equals(c.operation()) && "rule-stale".equals(c.key())));
        assertTrue(replay.stream().anyMatch(c -> "admin.auth.built-in-user".equals(c.namespace()) && "delete".equals(c.operation()) && "user-stale".equals(c.key())));
        assertTrue(replay.stream().anyMatch(c -> "admin.security.blacklist".equals(c.namespace()) && "delete".equals(c.operation()) && staleBlacklist.equals(c.value())));

        int lastDeleteIdx = -1;
        int firstLiveIdx = replay.size();
        for (int i = 0; i < replay.size(); i++) {
            String op = replay.get(i).operation();
            if ("unregister".equals(op) || "remove".equals(op) || "delete".equals(op)) {
                lastDeleteIdx = i;
            } else {
                firstLiveIdx = Math.min(firstLiveIdx, i);
            }
        }
        assertTrue(lastDeleteIdx < firstLiveIdx, "compensating deletes must precede live entries");
    }

    @Test
    void shouldRejectCorruptedTruncatedAndBadHeaderSnapshots() throws Exception {
        CompactedMetadataState.SnapshotData data = new CompactedMetadataState.SnapshotData(
            5L,
            List.of(new MetadataCommand("route.subscription", "register", "a/b", null, "node-1"))
        );
        byte[] valid = MetadataSnapshotCodec.encode(data);

        // 1. Bit flip
        byte[] flipped = valid.clone();
        flipped[10] ^= 0x01;
        assertThrows(IOException.class, () -> MetadataSnapshotCodec.decodeVerified(flipped));

        // 2. Truncated
        byte[] truncated = new byte[valid.length - 5];
        System.arraycopy(valid, 0, truncated, 0, truncated.length);
        assertThrows(IOException.class, () -> MetadataSnapshotCodec.decodeVerified(truncated));

        // 3. Too small
        assertThrows(IOException.class, () -> MetadataSnapshotCodec.decodeVerified(new byte[8]));

        // 4. Bad magic with valid CRC32
        byte[] badMagic = valid.clone();
        badMagic[0] = 0x00;
        writeCrc32(badMagic);
        assertThrows(IOException.class, () -> MetadataSnapshotCodec.decodeVerified(badMagic));

        // 5. Unsupported version with valid CRC32
        byte[] badVersion = valid.clone();
        badVersion[5] = 99;
        writeCrc32(badVersion);
        assertThrows(IOException.class, () -> MetadataSnapshotCodec.decodeVerified(badVersion));
    }

    private static String encodeBlacklistV1(String type, String value, long createdAt, String source) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeByte(1);
        writeLenString(dos, type);
        writeLenString(dos, value);
        dos.writeLong(createdAt);
        writeLenString(dos, source);
        dos.flush();
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static void writeLenString(DataOutputStream dos, String value) throws Exception {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        dos.writeInt(bytes.length);
        dos.write(bytes);
    }

    private static void writeCrc32(byte[] framed) {
        int bodyLen = framed.length - 4;
        java.util.zip.CRC32 crc32 = new java.util.zip.CRC32();
        crc32.update(framed, 0, bodyLen);
        int checksum = (int) crc32.getValue();
        framed[bodyLen] = (byte) ((checksum >>> 24) & 0xFF);
        framed[bodyLen + 1] = (byte) ((checksum >>> 16) & 0xFF);
        framed[bodyLen + 2] = (byte) ((checksum >>> 8) & 0xFF);
        framed[bodyLen + 3] = (byte) (checksum & 0xFF);
    }
}
