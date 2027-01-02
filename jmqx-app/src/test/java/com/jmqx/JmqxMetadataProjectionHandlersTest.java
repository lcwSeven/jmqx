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

package com.jmqx;

import com.jmqx.admin.embedded.AdminConfigCodec;
import com.jmqx.admin.embedded.BuiltInDatabaseUserService;
import com.jmqx.admin.embedded.EmbeddedAdminStateStore;
import com.jmqx.auth.BuiltInUserStore;
import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.NodeRole;
import com.jmqx.cluster.membership.ClusterMember;
import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JmqxMetadataProjectionHandlersTest {

    @Test
    void shouldProjectMembershipRoutesSessionsRetainedBlacklistConfigsAndUsers() {
        DefaultGlobalSubscriptionRegistry globalRoutes = new DefaultGlobalSubscriptionRegistry();
        LocalSessionRegistry sessionRegistry = new LocalSessionRegistry();
        Map<String, RetainedMessage> retainedMap = new LinkedHashMap<>();
        RetainedMessageStore retainedStore = new RetainedMessageStore() {
            @Override
            public void saveOrRemove(RetainedMessage message) {
                if (message.payload() == null || message.payload().length == 0) {
                    retainedMap.remove(message.topic());
                } else {
                    retainedMap.put(message.topic(), message);
                }
            }

            @Override
            public List<RetainedMessage> findByTopicFilter(String topicFilter) {
                return new ArrayList<>(retainedMap.values());
            }
        };
        EmbeddedAdminStateStore adminStore = new EmbeddedAdminStateStore();
        InMemoryBuiltInUserStore userStore = new InMemoryBuiltInUserStore();
        BuiltInDatabaseUserService userService = new BuiltInDatabaseUserService(userStore);
        AtomicInteger evictedCount = new AtomicInteger();
        ClientAuthenticator authenticator = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow();
            }

            @Override
            public void evictCache(String clientId, String username) {
                evictedCount.incrementAndGet();
            }
        };
        Set<String> blockedIds = ConcurrentHashMap.newKeySet();
        ClientBlacklist blacklist = new ClientBlacklist() {
            @Override
            public boolean isBlocked(String clientId, String clientIp) {
                return blockedIds.contains(clientId);
            }

            @Override
            public void upsert(String type, String value) {
                blockedIds.add(value);
            }

            @Override
            public void remove(String type, String value) {
                blockedIds.remove(value);
            }
        };
        AtomicBoolean secApplied = new AtomicBoolean();
        AtomicBoolean clusterApplied = new AtomicBoolean();
        AtomicBoolean bridgeApplied = new AtomicBoolean();

        JmqxMetadataProjectionHandlers handlers = new JmqxMetadataProjectionHandlers(
            globalRoutes,
            "default",
            sessionRegistry,
            retainedStore,
            adminStore,
            userService,
            authenticator,
            blacklist,
            (clusterId, cfg) -> secApplied.set(true),
            (clusterId, cfg) -> clusterApplied.set(true),
            (clusterId, cfg) -> bridgeApplied.set(true)
        );
        ClusterMembershipRegistry membership = new ClusterMembershipRegistry();
        handlers.setMembershipRegistry(membership);

        // 1. Membership upsert & remove
        long now = System.currentTimeMillis();
        ClusterMember member = new ClusterMember("node-2", NodeRole.CORE, "10.0.0.2:7900", "10.0.0.2:18081", false, now, now + 15_000L);
        handlers.applyClusterMembershipCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "upsert", "node-2", member.encodeValue(), "node-2"
        ));
        assertEquals(1, membership.activeMembers(now).size());
        handlers.applyClusterMembershipCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "remove", "node-2", "", "node-2"
        ));
        assertTrue(membership.activeMembers(now).isEmpty());

        // 2. Route subscription register & unregister
        handlers.applyRouteSubscriptionCommand(1L, new MetadataCommand(
            ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "register", "sensors/+/temp", null, "node-2"
        ));
        assertTrue(globalRoutes.match("sensors/a/temp").normalNodes().contains("node-2"));
        handlers.applyRouteSubscriptionCommand(2L, new MetadataCommand(
            ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "unregister", "sensors/+/temp", null, "node-2"
        ));
        assertTrue(globalRoutes.match("sensors/a/temp").normalNodes().isEmpty());

        // 3. Client online (stale kick vs newer ignore vs self ignore), evict cache, admin kick
        EmbeddedChannel staleCh = new EmbeddedChannel();
        sessionRegistry.register(new ClientSession(
            "c1", staleCh, "mqtt", true, 0L, "alice", "127.0.0.1", 60, false, Instant.ofEpochMilli(1000L), MqttVersion.MQTT_5
        ));
        // Ignore self-node event
        handlers.applyClientOnlineCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "c1", "2000", "node-1"
        ));
        assertTrue(staleCh.isActive());
        // Ignore stale event (older timestamp)
        handlers.applyClientOnlineCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "c1", "500", "node-2"
        ));
        assertTrue(staleCh.isActive());
        // Kick when remote node connects later
        handlers.applyClientOnlineCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.SESSION_NAMESPACE, "online", "c1", "2000", "node-2"
        ));
        assertFalse(staleCh.isActive());

        handlers.applyClientOnlineCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.SESSION_NAMESPACE, "auth_cache_evict", "c1", "alice", "node-2"
        ));
        assertEquals(1, evictedCount.get());

        EmbeddedChannel kickedCh = new EmbeddedChannel();
        sessionRegistry.register(new ClientSession(
            "c2", kickedCh, "mqtt", true, 0L, "bob", "127.0.0.1", 60, false, Instant.ofEpochMilli(3000L), MqttVersion.MQTT_5
        ));
        handlers.applyClientOnlineCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.SESSION_NAMESPACE, "kick", "c2", "", "admin"
        ));
        assertFalse(kickedCh.isActive());

        // 4. Blacklist upsert & delete
        EmbeddedChannel blockedCh = new EmbeddedChannel();
        sessionRegistry.register(new ClientSession(
            "bad-1", blockedCh, "mqtt", true, 0L, "eve", "127.0.0.1", 60, false, Instant.now(), MqttVersion.MQTT_5
        ));
        EmbeddedAdminStateStore.BlacklistEntry entry =
            new EmbeddedAdminStateStore.BlacklistEntry("clientId", "bad-1", now, "admin");
        handlers.applyAdminBlacklistCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE, "upsert", "default",
            AdminConfigCodec.encodeBlacklistEntryToString(entry), "node-1"
        ));
        assertTrue(blacklist.isBlocked("bad-1", "1.2.3.4"));
        assertFalse(blockedCh.isActive());
        handlers.applyAdminBlacklistCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE, "delete", "default",
            AdminConfigCodec.encodeBlacklistEntryToString(entry), "node-1"
        ));
        assertFalse(blacklist.isBlocked("bad-1", "1.2.3.4"));

        // 5. Retained upsert v1, upsert v2 (with expiry), invalid base64, remove
        String b64 = Base64.getEncoder().encodeToString("25.0".getBytes(StandardCharsets.UTF_8));
        handlers.applyRetainedCommand(3L, "node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "s/v1", "1|" + b64, "node-2"
        ));
        assertArrayEquals("25.0".getBytes(StandardCharsets.UTF_8), retainedMap.get("s/v1").payload());
        long expiry = now + 60_000L;
        handlers.applyRetainedCommand(4L, "node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "s/v2", "2|" + expiry + "|" + b64, "node-2"
        ));
        assertEquals(expiry, retainedMap.get("s/v2").expireAtMs());
        handlers.applyRetainedCommand(5L, "node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "upsert", "s/bad", "1|!!!invalid!!!", "node-2"
        ));
        assertFalse(retainedMap.containsKey("s/bad"));
        handlers.applyRetainedCommand(6L, "node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "remove", "s/v1", "", "node-2"
        ));
        assertFalse(retainedMap.containsKey("s/v1"));

        // 6. Admin security / cluster / bridge configs
        handlers.applyAdminSecurityConfigCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_SECURITY_NAMESPACE, "upsert", "default",
            AdminConfigCodec.encodeSecurityConfigToString(EmbeddedAdminStateStore.SecurityConfig.defaultConfig()), "node-1"
        ));
        assertTrue(secApplied.get());
        handlers.applyAdminClusterConfigCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_CLUSTER_NAMESPACE, "upsert", "default",
            AdminConfigCodec.encodeClusterConfigToString(
                new EmbeddedAdminStateStore.ClusterConfig(List.of("127.0.0.1:7800"), List.of(), true, 100)
            ), "node-1"
        ));
        assertTrue(clusterApplied.get());
        handlers.applyAdminBridgeConfigCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BRIDGE_NAMESPACE, "upsert", "default",
            AdminConfigCodec.encodeBridgeConfigToString(EmbeddedAdminStateStore.BridgeConfig.defaults()), "node-1"
        ));
        assertTrue(bridgeApplied.get());

        // 7. Built-in users upsert, delete, clear
        handlers.applyBuiltInUserCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "u1",
            "{\"passwordHash\":\"h\",\"salt\":\"\",\"iterations\":1,\"superuser\":false}", "node-1"
        ));
        assertEquals(1, userStore.listAll().size());
        handlers.applyBuiltInUserCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "delete", "u1", "", "node-1"
        ));
        assertTrue(userStore.listAll().isEmpty());
        handlers.applyBuiltInUserCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "upsert", "u2",
            "{\"passwordHash\":\"h\",\"salt\":\"\",\"iterations\":1,\"superuser\":false}", "node-1"
        ));
        handlers.applyBuiltInUserCommand("node-1", new MetadataCommand(
            ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "clear", "", "", "node-1"
        ));
        assertTrue(userStore.listAll().isEmpty());
    }

    private static final class InMemoryBuiltInUserStore implements BuiltInUserStore {
        private final Map<String, String> data = new LinkedHashMap<>();

        @Override
        public String get(String principal) {
            return data.get(principal);
        }

        @Override
        public Map<String, String> listAll() {
            return new LinkedHashMap<>(data);
        }

        @Override
        public void put(String principal, String encodedCredential) {
            data.put(principal, encodedCredential);
        }

        @Override
        public void delete(String principal) {
            data.remove(principal);
        }

        @Override
        public void deleteAll() {
            data.clear();
        }
    }
}
