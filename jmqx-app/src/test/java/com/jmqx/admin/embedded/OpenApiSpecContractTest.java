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

import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.observability.GracefulDrainController;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.rule.RuleEngine;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.trace.LogTraceManager;
import com.jmqx.transport.ConnectionMetrics;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiSpecContractTest {

    @SuppressWarnings("unchecked")
    @Test
    void shouldLoadValidOpenApi303SpecAndMatchV2RouterEndpoints() throws Exception {
        Path specPath = Files.exists(Path.of("../docs/openapi.yaml"))
            ? Path.of("../docs/openapi.yaml")
            : Path.of("docs/openapi.yaml");
        assertTrue(Files.isRegularFile(specPath), "docs/openapi.yaml must exist");

        Map<String, Object> spec = new Yaml().load(Files.readString(specPath, StandardCharsets.UTF_8));
        assertEquals("3.0.3", spec.get("openapi"));
        assertNotNull(spec.get("info"));

        Map<String, Object> components = (Map<String, Object>) spec.get("components");
        assertNotNull(components);
        Map<String, Object> schemes = (Map<String, Object>) components.get("securitySchemes");
        assertTrue(schemes.containsKey("BearerSession"));
        assertTrue(schemes.containsKey("BasicAuth"));
        assertTrue(schemes.containsKey("InternalToken"));
        Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
        assertTrue(schemas.containsKey("NodeStatus"));
        assertTrue(schemas.containsKey("LogTraceRule"));
        assertTrue(schemas.containsKey("UpsertRuleRequest"));

        Map<String, Object> paths = (Map<String, Object>) spec.get("paths");
        for (String requiredPath : List.of(
            "/healthz", "/readyz", "/metrics",
            "/api/v1/admin/login", "/api/v1/admin/logout", "/api/v1/admin/session", "/api/v1/admin/password",
            "/api/v2/status", "/api/v2/cluster/members", "/api/v2/node/drain",
            "/api/v2/subscriptions", "/api/v2/retained", "/api/v2/retained/delete",
            "/api/v2/traces", "/api/v2/traces/{name}", "/api/v2/traces/{name}/stop",
            "/api/v2/traces/{name}/clear", "/api/v2/traces/{name}/logs", "/api/v2/traces/{name}/download",
            "/api/v2/rules", "/api/v2/rules/{id}"
        )) {
            assertTrue(paths.containsKey(requiredPath), "missing OpenAPI path: " + requiredPath);
        }

        // Exercise every documented /api/v2 operation against a live AdminApiV2Router instance.
        Map<String, RetainedMessage> retainedMap = new LinkedHashMap<>();
        retainedMap.put("sensors/a", new RetainedMessage("sensors/a", "22.5".getBytes(StandardCharsets.UTF_8), 1, true));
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

        LocalSessionRegistry sessionRegistry = new LocalSessionRegistry();
        try (RuleEngine ruleEngine = new RuleEngine()) {
            AdminApiV2Router router = new AdminApiV2Router(
                "node-1", "CORE", "127.0.0.1",
                new ConnectionMetrics(),
                sessionRegistry,
                new ClusterMembershipRegistry(),
                ruleEngine,
                null,
                new GracefulDrainController(sessionRegistry, null, null),
                null
            );
            router.setSubscriptionRegistry(new LocalSubscriptionRegistry());
            router.setRetainedMessageStore(retainedStore);
            router.setLogTraceManager(new LogTraceManager());

            assertEquals(200, call(router, "GET", "/api/v2/status", Map.of(), "").status());
            assertEquals(200, call(router, "GET", "/api/v2/cluster/members", Map.of(), "").status());
            assertEquals(200, call(router, "GET", "/api/v2/subscriptions", Map.of(), "").status());
            assertEquals(200, call(router, "GET", "/api/v2/retained", Map.of(), "").status());
            assertEquals(200, call(router, "POST", "/api/v2/retained/delete", Map.of(), "{\"topic\":\"sensors/a\"}").status());
            assertTrue(retainedMap.isEmpty());

            // Traces lifecycle
            assertEquals(200, call(router, "GET", "/api/v2/traces", Map.of(), "").status());
            assertEquals(404, call(router, "GET", "/api/v2/traces/missing", Map.of(), "").status());
            assertEquals(200, call(router, "POST", "/api/v2/traces", Map.of(),
                "{\"name\":\"t1\",\"type\":\"clientid\",\"filter\":\"dev-1\",\"durationMinutes\":10}").status());
            assertEquals(200, call(router, "GET", "/api/v2/traces/t1", Map.of(), "").status());
            assertEquals(200, call(router, "GET", "/api/v2/traces/t1/logs", Map.of("limit", "100"), "").status());
            assertEquals(200, call(router, "GET", "/api/v2/traces/t1/download", Map.of(), "").status());
            assertEquals(200, call(router, "POST", "/api/v2/traces/t1/clear", Map.of(), "").status());
            assertEquals(200, call(router, "POST", "/api/v2/traces/t1/stop", Map.of(), "").status());
            assertEquals(200, call(router, "DELETE", "/api/v2/traces/t1", Map.of(), "").status());

            // Rules lifecycle + invalid SQL validation
            assertEquals(200, call(router, "GET", "/api/v2/rules", Map.of(), "").status());
            assertEquals(400, call(router, "POST", "/api/v2/rules", Map.of(),
                "{\"id\":\"bad\",\"sql\":\"NOT VALID SQL\"}").status());
            assertEquals(200, call(router, "POST", "/api/v2/rules", Map.of(),
                "{\"id\":\"r1\",\"sql\":\"SELECT * FROM \\\"sensors/+\\\"\",\"sinks\":[{\"type\":\"log\"}]}").status());
            assertEquals(200, call(router, "DELETE", "/api/v2/rules/r1", Map.of(), "").status());

            // Drain status & start
            assertEquals(200, call(router, "GET", "/api/v2/node/drain", Map.of(), "").status());
            assertEquals(200, call(router, "POST", "/api/v2/node/drain", Map.of(), "{\"ratePerSecond\":100}").status());
        }
    }

    private static ResponseResult call(
        AdminApiV2Router router,
        String method,
        String path,
        Map<String, String> query,
        String body
    ) {
        AtomicInteger status = new AtomicInteger(-1);
        AtomicReference<String> json = new AtomicReference<>("");
        assertTrue(router.tryHandle(method, path, query, body, (s, payload) -> {
            status.set(s);
            json.set(payload);
        }), "router should handle " + method + " " + path);
        return new ResponseResult(status.get(), json.get());
    }

    private record ResponseResult(int status, String body) {
    }
}
