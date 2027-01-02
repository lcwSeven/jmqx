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

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminApiV1CodecTest {

    @Test
    void shouldEscapeAndExtractNestedJsonFieldsAndQueryParams() {
        assertEquals("a\\\"b\\nc\\\\d", AdminApiV1JsonMapper.escape("a\"b\nc\\d"));
        assertEquals("", AdminApiV1JsonMapper.escape(null));

        String json = "{\"top\":\"v1\",\"nested\":{\"flag\":true,\"count\":42,\"items\":[\"x\",\" \",\"y\"]}}";
        assertEquals("v1", AdminApiV1JsonMapper.extractString(json, "top"));
        assertTrue(AdminApiV1JsonMapper.extractBoolean(json, "flag", false));
        assertEquals(42, AdminApiV1JsonMapper.extractInt(json, "count", -1));
        assertEquals(42L, AdminApiV1JsonMapper.extractLong(json, "count", -1L));
        assertEquals(List.of("x", "y"), AdminApiV1JsonMapper.extractStringList(json, "items"));
        assertNotNull(AdminApiV1JsonMapper.extractObject(json, "nested"));
        assertNull(AdminApiV1JsonMapper.extractString(json, "missing"));

        Map<String, String> query = AdminApiV1JsonMapper.parseQuery("clusterId=prod&clientId=c%201&flagOnly");
        assertEquals("prod", query.get("clusterId"));
        assertEquals("c 1", query.get("clientId"));
        assertEquals("", query.get("flagOnly"));
    }

    @Test
    void shouldMergePartialUpdatesForClusterBridgeAndSecurityConfigs() {
        EmbeddedAdminStateStore.ClusterConfig currentCluster =
            new EmbeddedAdminStateStore.ClusterConfig(List.of("c1:7800"), List.of("r1:7900"), true, 100);
        EmbeddedAdminStateStore.ClusterConfig updatedCluster =
            AdminApiV1RequestParser.parseClusterConfig("{\"coreAcceptClientConnections\":false}", currentCluster);
        assertEquals(List.of("c1:7800"), updatedCluster.coreNodes());
        assertFalse(updatedCluster.coreAcceptClientConnections());
        assertEquals(100, updatedCluster.sharedSubscriptionMaxMembersPerGroup());
        assertTrue(AdminApiV1JsonMapper.toClusterConfigJson(updatedCluster).contains("\"coreAcceptClientConnections\":false"));

        EmbeddedAdminStateStore.BridgeConfig currentBridge = EmbeddedAdminStateStore.BridgeConfig.defaults();
        EmbeddedAdminStateStore.BridgeConfig enabledNoTypes =
            AdminApiV1RequestParser.parseBridgeConfig("{\"enabled\":true}", currentBridge);
        assertNotNull(AdminApiV1RequestParser.validateBridgeConfig(enabledNoTypes));

        EmbeddedAdminStateStore.BridgeConfig updatedBridge = AdminApiV1RequestParser.parseBridgeConfig(
            "{\"enabled\":true,\"types\":[\"kafka\"],\"kafka\":{\"enabled\":true,\"topic\":\"events\"}}",
            currentBridge
        );
        assertNull(AdminApiV1RequestParser.validateBridgeConfig(updatedBridge));
        assertTrue(updatedBridge.kafka().enabled());
        assertEquals("events", updatedBridge.kafka().topic());
        assertTrue(AdminApiV1JsonMapper.toBridgeConfigJson(updatedBridge).contains("\"topic\":\"events\""));

        EmbeddedAdminStateStore.SecurityConfig currentSecurity = EmbeddedAdminStateStore.SecurityConfig.defaultConfig();
        EmbeddedAdminStateStore.SecurityConfig updatedSecurity = AdminApiV1RequestParser.parseSecurityConfig(
            "{\"authEnabled\":true,\"authChain\":[\"built_in_database\"],\"cacheTtlMs\":15000}",
            currentSecurity
        );
        assertTrue(updatedSecurity.authEnabled());
        assertEquals(List.of("built_in_database"), updatedSecurity.authChain());
        assertEquals(15000L, updatedSecurity.cacheTtlMs());
        assertTrue(AdminApiV1JsonMapper.toSecurityConfigJson(updatedSecurity).contains("\"cacheTtlMs\":15000"));
    }

    @Test
    void shouldParseClientSnapshotAndBlacklistEntry() {
        EmbeddedAdminStateStore.ClientSnapshot snapshot = AdminApiV1RequestParser.parseClientSnapshot(
            "{\"clientId\":\"dev-1\",\"nodeId\":\"core-1\",\"keepAliveSeconds\":60,\"username\":\"u1\"}"
        );
        assertEquals("dev-1", snapshot.clientId());
        assertEquals("core-1", snapshot.nodeId());
        assertEquals(60, snapshot.keepAliveSeconds());
        assertEquals("u1", snapshot.username());

        assertNull(AdminApiV1RequestParser.parseBlacklistEntry("{\"type\":\"clientId\",\"value\":\" \"}", "admin"));
        EmbeddedAdminStateStore.BlacklistEntry ipEntry =
            AdminApiV1RequestParser.parseBlacklistEntry("{\"type\":\"ip\",\"value\":\"10.0.0.1\"}", "admin");
        assertNotNull(ipEntry);
        assertEquals("ip", ipEntry.type());
        assertEquals("10.0.0.1", ipEntry.value());
        assertEquals("admin", ipEntry.source());

        EmbeddedAdminStateStore.BlacklistEntry fallbackEntry =
            AdminApiV1RequestParser.parseBlacklistEntry("{\"type\":\"other\",\"value\":\"bad-client\"}", "admin");
        assertNotNull(fallbackEntry);
        assertEquals("clientId", fallbackEntry.type());
        assertEquals("bad-client", fallbackEntry.value());
    }
}
