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

package com.jmqx.admin.embedded;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RocksDbAdminStateStoreAndCodecTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldRoundTripAdminConfigCodecsAndRejectInvalidInputs() {
        EmbeddedAdminStateStore.ClusterConfig clusterCfg = new EmbeddedAdminStateStore.ClusterConfig(
            List.of("10.0.0.1:7800", "10.0.0.2:7800"),
            List.of("10.0.0.3:7800"),
            false,
            512
        );
        String clusterEncoded = AdminConfigCodec.encodeClusterConfigToString(clusterCfg);
        assertEquals(clusterCfg, AdminConfigCodec.decodeClusterConfigFromString(clusterEncoded));
        assertNull(AdminConfigCodec.decodeClusterConfigFromString(""));
        assertNull(AdminConfigCodec.decodeClusterConfigFromString("not-base64!!!"));

        EmbeddedAdminStateStore.SecurityConfig secCfg = EmbeddedAdminStateStore.SecurityConfig.defaultConfig();
        String secEncoded = AdminConfigCodec.encodeSecurityConfigToString(secCfg);
        EmbeddedAdminStateStore.SecurityConfig secDecoded = AdminConfigCodec.decodeSecurityConfigFromString(secEncoded);
        assertNotNull(secDecoded);
        assertEquals(secCfg.authEnabled(), secDecoded.authEnabled());
        assertEquals(secCfg.aclEnabled(), secDecoded.aclEnabled());
        assertEquals(secCfg.cacheTtlMs(), secDecoded.cacheTtlMs());
        assertNull(AdminConfigCodec.decodeSecurityConfigFromString(null));
        assertNull(AdminConfigCodec.decodeSecurityConfigFromString("%%%"));

        EmbeddedAdminStateStore.BridgeConfig bridgeCfg = EmbeddedAdminStateStore.BridgeConfig.defaults();
        String bridgeEncoded = AdminConfigCodec.encodeBridgeConfigToString(bridgeCfg);
        EmbeddedAdminStateStore.BridgeConfig bridgeDecoded = AdminConfigCodec.decodeBridgeConfigFromString(bridgeEncoded);
        assertNotNull(bridgeDecoded);
        assertEquals(bridgeCfg.enabled(), bridgeDecoded.enabled());
        assertEquals(bridgeCfg.asyncQueueCapacity(), bridgeDecoded.asyncQueueCapacity());
        assertEquals(bridgeCfg.kafka().topic(), bridgeDecoded.kafka().topic());
        assertEquals(bridgeCfg.rocketmq().topic(), bridgeDecoded.rocketmq().topic());
        assertEquals(bridgeCfg.mysql().table(), bridgeDecoded.mysql().table());
        assertNull(AdminConfigCodec.decodeBridgeConfigFromString(" "));
        assertNull(AdminConfigCodec.decodeBridgeConfigFromString("bad!!"));

        EmbeddedAdminStateStore.BlacklistEntry entry = new EmbeddedAdminStateStore.BlacklistEntry(
            "clientId", "bad-device", 123456L, "admin"
        );
        String entryEncoded = AdminConfigCodec.encodeBlacklistEntryToString(entry);
        assertEquals(entry, AdminConfigCodec.decodeBlacklistEntryFromString(entryEncoded));
        assertNull(AdminConfigCodec.decodeBlacklistEntryFromString(""));
        assertNull(AdminConfigCodec.decodeBlacklistEntryFromString("***"));
    }

    @Test
    void shouldPersistAndReplayAdminStateAcrossRocksDbRestart() {
        String dbPath = tempDir.resolve("admin-state").toString();
        EmbeddedAdminStateStore.ClusterConfig clusterCfg = new EmbeddedAdminStateStore.ClusterConfig(
            List.of("127.0.0.1:7800"), List.of("127.0.0.1:7801"), true, 200
        );
        EmbeddedAdminStateStore.SecurityConfig secCfg = new EmbeddedAdminStateStore.SecurityConfig(
            true, List.of("file"), false,
            EmbeddedAdminStateStore.AclHttpConfig.defaults(),
            EmbeddedAdminStateStore.AclFileConfig.defaults(),
            EmbeddedAdminStateStore.AclRedisConfig.defaults(),
            true, List.of("built_in_database"), 15_000L,
            EmbeddedAdminStateStore.AuthHttpConfig.defaults(),
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig.defaults(),
            EmbeddedAdminStateStore.AuthRedisConfig.defaults(),
            EmbeddedAdminStateStore.AuthMysqlConfig.defaults(),
            EmbeddedAdminStateStore.AuthPostgresqlConfig.defaults()
        );
        EmbeddedAdminStateStore.BridgeConfig bridgeCfg = new EmbeddedAdminStateStore.BridgeConfig(
            true, List.of("kafka"), List.of("devices/#"), true, 2048, 2,
            EmbeddedAdminStateStore.BridgeKafkaConfig.defaults(),
            EmbeddedAdminStateStore.BridgeRocketmqConfig.defaults(),
            EmbeddedAdminStateStore.BridgeMysqlConfig.defaults()
        );
        EmbeddedAdminStateStore.NodeMetrics metrics = new EmbeddedAdminStateStore.NodeMetrics(
            "core-1", "127.0.0.1", "CORE", 1024L, 2048L, 42, 9999L,
            10, 1, 0, 0, 2, 8, 50, 2, 0, 0, 1, 4
        );
        EmbeddedAdminStateStore.BlacklistEntry keepEntry =
            new EmbeddedAdminStateStore.BlacklistEntry("clientId", "blocked-1", 100L, "admin");
        EmbeddedAdminStateStore.BlacklistEntry dropEntry =
            new EmbeddedAdminStateStore.BlacklistEntry("ip", "10.0.0.99", 101L, "admin");
        EmbeddedAdminStateStore.AuditLogEntry audit =
            new EmbeddedAdminStateStore.AuditLogEntry("audit-1", "default", "cluster.config.updated", "admin", 5000L, "{}", "{}");

        try (RocksDbAdminStateStore store = new RocksDbAdminStateStore(dbPath)) {
            store.setAdminAuthConfig(new AdminAuthRuntime.Config("ops", "s3cr3t!", "super_admin"));
            assertTrue(store.hasAdminAuthConfig());
            store.createCluster("edge", "Edge Cluster", "10.1.0.1:7800");
            store.setClusterConfig("edge", clusterCfg);
            store.setSecurityConfig("edge", secCfg);
            store.setBridgeConfig("edge", bridgeCfg);
            assertTrue(store.hasClusterConfig("edge"));
            assertTrue(store.hasSecurityConfig("edge"));
            assertTrue(store.hasBridgeConfig("edge"));
            assertNotNull(store.getFullConfig("edge"));

            store.upsertNodeMetrics("edge", metrics);
            store.upsertBlacklistEntry("edge", keepEntry);
            store.upsertBlacklistEntry("edge", dropEntry);
            store.removeBlacklistEntry("edge", "ip", "10.0.0.99");
            store.appendAuditLog("edge", audit);

            EmbeddedAdminStateStore.ClientSnapshot snap = new EmbeddedAdminStateStore.ClientSnapshot(
                "dev-1", "core-1", "127.0.0.1", 60, "mqtt", "alice", 1234L, List.of("a/b")
            );
            store.upsertClientSnapshot("edge", snap);
            store.replaceClientSubscriptions("edge", "dev-1", List.of("x/y", "z/#"));
            assertEquals(List.of("x/y", "z/#"), store.getClientSnapshot("edge", "dev-1").subscribedTopics());
            assertEquals(1, store.listClientSnapshots("edge").size());
            store.removeClientSnapshot("edge", "dev-1");
            assertTrue(store.listClientSnapshots("edge").isEmpty());
        }

        try (RocksDbAdminStateStore reopened = new RocksDbAdminStateStore(dbPath)) {
            assertTrue(reopened.hasAdminAuthConfig());
            assertEquals("ops", reopened.getAdminAuthConfig().username());
            assertEquals("s3cr3t!", reopened.getAdminAuthConfig().password());
            assertEquals("Edge Cluster", reopened.getClusterSummary("edge").displayName());
            assertEquals(200, reopened.getClusterConfig("edge").sharedSubscriptionMaxMembersPerGroup());
            assertEquals(15_000L, reopened.getSecurityConfig("edge").cacheTtlMs());
            assertTrue(reopened.getBridgeConfig("edge").enabled());
            assertEquals(List.of("kafka"), reopened.getBridgeConfig("edge").types());
            assertEquals(1, reopened.listNodeMetrics("edge").size());
            assertEquals(42, reopened.listNodeMetrics("edge").get(0).connectedClients());
            assertEquals(1, reopened.listBlacklistEntries("edge").size());
            assertEquals("blocked-1", reopened.listBlacklistEntries("edge").get(0).value());
            assertEquals(1, reopened.listAuditLogs("edge", 10).size());
            assertEquals("audit-1", reopened.listAuditLogs("edge", 10).get(0).id());
            assertFalse(reopened.listClusters().isEmpty());
        }
    }
}
