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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.transport.ConnectionMetrics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminApiV1EndToEndTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String INTERNAL_TOKEN = "it-internal-token";

    @TempDir
    Path tempDir;

    @Test
    void shouldExerciseAdminApiV1EndpointsEndToEnd() throws Exception {
        RocksDbAdminStateStore stateStore = new RocksDbAdminStateStore(tempDir.resolve("admin-v1").toString());
        AdminAuthRuntime authRuntime = new AdminAuthRuntime(new AdminAuthRuntime.Config("admin", "secret-pass", "super_admin"));
        AtomicBoolean securityApplied = new AtomicBoolean(false);
        AtomicBoolean clusterApplied = new AtomicBoolean(false);
        AtomicBoolean bridgeApplied = new AtomicBoolean(false);
        AtomicBoolean blacklistCalled = new AtomicBoolean(false);
        AtomicBoolean userUpserted = new AtomicBoolean(false);

        AdminPanelServer server = new AdminPanelServer(
            "127.0.0.1",
            0,
            "/admin",
            "http://127.0.0.1:18080",
            authRuntime,
            "default",
            "node-1",
            "127.0.0.1",
            "CORE",
            new LocalSessionRegistry(),
            new LocalSubscriptionRegistry(),
            new ConnectionMetrics(),
            () -> null,
            stateStore,
            null,
            null,
            null,
            (clusterId, cfg) -> securityApplied.set(true),
            (clusterId, cfg) -> clusterApplied.set(true),
            (clusterId, cfg) -> bridgeApplied.set(true),
            (clusterId, clientId) -> {
            },
            new AdminPanelServer.BlacklistUpdater() {
                @Override
                public void upsert(String clusterId, EmbeddedAdminStateStore.BlacklistEntry entry) {
                    blacklistCalled.set(true);
                }

                @Override
                public void delete(String clusterId, String type, String value) {
                }
            },
            new AdminPanelServer.BuiltInDatabaseUsersUpdater() {
                @Override
                public void upsert(
                    String clusterId,
                    EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
                    String userId,
                    String password,
                    boolean superuser
                ) {
                    userUpserted.set(true);
                }

                @Override
                public int importUsers(
                    String clusterId,
                    EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
                    List<BuiltInDatabaseUserService.UserInput> users
                ) {
                    return users.size();
                }

                @Override
                public void delete(String clusterId, String userId) {
                }

                @Override
                public void deleteAll(String clusterId) {
                }
            },
            new BuiltInDatabaseUserService(new com.jmqx.auth.BuiltInUserStore() {
                @Override
                public String get(String principal) {
                    return null;
                }

                @Override
                public java.util.Map<String, String> listAll() {
                    return java.util.Map.of();
                }

                @Override
                public void put(String principal, String encodedCredential) {
                }

                @Override
                public void delete(String principal) {
                }

                @Override
                public void deleteAll() {
                }
            })
        );
        server.setInternalToken(INTERNAL_TOKEN);
        server.start();
        String base = "http://127.0.0.1:" + server.boundPort();
        HttpClient http = HttpClient.newHttpClient();

        try {
            // Login to obtain Bearer session token
            HttpResponse<String> loginResp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/login"))
                    .header("Content-Type", "application/json")
                    .header("Origin", base)
                    .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"admin\",\"password\":\"secret-pass\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, loginResp.statusCode(), loginResp.body());
            JsonNode loginJson = JSON.readTree(loginResp.body());
            String token = loginJson.path("token").asText();
            String authHeader = "Bearer " + token;

            assertEquals(200, get(http, base + "/api/v1/admin/session", authHeader).statusCode());
            assertEquals(200, get(http, base + "/api/v1/clusters", authHeader).statusCode());
            assertEquals(200, post(http, base + "/api/v1/clusters", authHeader,
                "{\"clusterId\":\"lab\",\"displayName\":\"Lab\",\"seedCoreNode\":\"127.0.0.1:7800\"}").statusCode());
            assertEquals(200, get(http, base + "/api/v1/cluster/overview", authHeader).statusCode());
            assertEquals(200, get(http, base + "/api/v1/cluster/config", authHeader).statusCode());
            assertEquals(200, put(http, base + "/api/v1/cluster/config", authHeader,
                "{\"coreNodes\":[\"127.0.0.1:7800\"],\"replicantNodes\":[],\"coreAcceptClientConnections\":true,"
                    + "\"sharedSubscriptionMaxMembersPerGroup\":500}").statusCode());
            assertTrue(clusterApplied.get());

            assertEquals(200, get(http, base + "/api/v1/cluster/full-config", authHeader).statusCode());
            assertEquals(200, get(http, base + "/api/v1/security/config", authHeader).statusCode());
            assertEquals(200, put(http, base + "/api/v1/security/config", authHeader,
                "{\"authEnabled\":false,\"aclEnabled\":false}").statusCode());
            assertTrue(securityApplied.get());

            assertEquals(200, get(http, base + "/api/v1/bridge/config", authHeader).statusCode());
            assertEquals(200, put(http, base + "/api/v1/bridge/config", authHeader,
                "{\"enabled\":false,\"types\":[],\"topicFilters\":[]}").statusCode());
            assertTrue(bridgeApplied.get());

            assertEquals(200, get(http, base + "/api/v1/clients", authHeader).statusCode());
            assertEquals(200, post(http, base + "/api/v1/blacklist", authHeader,
                "{\"type\":\"clientId\",\"value\":\"evil-1\"}").statusCode());
            assertTrue(blacklistCalled.get());
            assertEquals(200, get(http, base + "/api/v1/blacklist", authHeader).statusCode());
            assertEquals(200, delete(http, base + "/api/v1/blacklist/clientId/evil-1", authHeader).statusCode());

            assertEquals(200, post(http, base + "/api/v1/auth/built-in/users", authHeader,
                "{\"userId\":\"dev1\",\"password\":\"pw1\",\"superuser\":false}").statusCode());
            assertTrue(userUpserted.get());
            assertEquals(200, get(http, base + "/api/v1/audit/logs?limit=20", authHeader).statusCode());

            // Logout revokes token
            assertEquals(200, post(http, base + "/api/v1/admin/logout", authHeader, "{}").statusCode());
            assertEquals(401, get(http, base + "/api/v1/admin/session", authHeader).statusCode());
        } finally {
            server.stop();
            stateStore.close();
        }
    }

    private static HttpResponse<String> get(HttpClient http, String url, String auth) throws Exception {
        return http.send(
            HttpRequest.newBuilder(URI.create(url)).header("Authorization", auth).GET().build(),
            HttpResponse.BodyHandlers.ofString()
        );
    }

    private static HttpResponse<String> post(HttpClient http, String url, String auth, String body) throws Exception {
        return http.send(
            HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", auth)
                .header("Content-Type", "application/json")
                .header("Origin", URI.create(url).getScheme() + "://" + URI.create(url).getAuthority())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString()
        );
    }

    private static HttpResponse<String> put(HttpClient http, String url, String auth, String body) throws Exception {
        return http.send(
            HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", auth)
                .header("Content-Type", "application/json")
                .header("Origin", URI.create(url).getScheme() + "://" + URI.create(url).getAuthority())
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString()
        );
    }

    private static HttpResponse<String> delete(HttpClient http, String url, String auth) throws Exception {
        return http.send(
            HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", auth)
                .header("Content-Type", "application/json")
                .header("Origin", URI.create(url).getScheme() + "://" + URI.create(url).getAuthority())
                .DELETE()
                .build(),
            HttpResponse.BodyHandlers.ofString()
        );
    }
}
