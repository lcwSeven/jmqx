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

package com.jmqx.observability;

import com.jmqx.acl.AllowAllAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.admin.embedded.AdminApiV2Router;
import com.jmqx.admin.embedded.AdminAuthRuntime;
import com.jmqx.admin.embedded.AdminPanelServer;
import com.jmqx.admin.embedded.EmbeddedAdminStateStore;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.cluster.NodeRole;
import com.jmqx.cluster.membership.ClusterMember;
import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.rule.RuleEngine;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.retained.RetainedStoreMetrics;
import com.jmqx.store.will.WillMessageStore;
import com.jmqx.trace.LogTraceManager;
import com.jmqx.transport.ConnectionMetrics;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttReasonCodeAndPropertiesVariableHeader;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObservabilityAndApiV2Test {

    @Test
    void shouldExposeProbesPrometheusMetricsApiV2AndGracefulDrain() throws Exception {
        LocalSessionRegistry sessionRegistry = new LocalSessionRegistry();
        LocalSubscriptionRegistry subscriptionRegistry = new LocalSubscriptionRegistry();
        ConnectionMetrics connectionMetrics = new ConnectionMetrics();
        connectionMetrics.onConnected();
        connectionMetrics.addInboundBytes(512);
        RuleEngine ruleEngine = new RuleEngine();
        ClusterMembershipRegistry membershipRegistry = new ClusterMembershipRegistry();
        long now = System.currentTimeMillis();
        membershipRegistry.upsert(new ClusterMember("node-1", NodeRole.CORE, "127.0.0.1:7900", "127.0.0.1:7800", false, now, now + 60_000L));

        ClientAuthenticator allowAllAuth = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }
        };
        ConcurrentHashMap<String, RetainedMessage> retainedMap = new ConcurrentHashMap<>();
        RetainedMessageStore inMemoryRetained = new RetainedMessageStore() {
            @Override
            public void saveOrRemove(RetainedMessage message) {
                if (message == null || message.topic() == null) {
                    return;
                }
                if (message.payload() == null || message.payload().length == 0) {
                    retainedMap.remove(message.topic());
                } else {
                    retainedMap.put(message.topic(), message);
                }
            }

            @Override
            public List<RetainedMessage> findByTopicFilter(String topicFilter) {
                return List.copyOf(retainedMap.values());
            }

            @Override
            public RetainedStoreMetrics metrics() {
                return new RetainedStoreMetrics(retainedMap.size(), 0, 0, 0, 0, 0);
            }

            @Override
            public void close() {
            }
        };

        MqttBrokerMessageHandler brokerHandler = new MqttBrokerMessageHandler(
            sessionRegistry,
            subscriptionRegistry,
            inMemoryRetained,
            allowAllAuth,
            ClientBlacklist.NOOP,
            new AllowAllAclAuthorizer(),
            new SharedSubscriptionManager(),
            null,
            false,
            true,
            Qos1InflightStore.NOOP,
            Qos2InflightStore.NOOP,
            WillMessageStore.NOOP,
            1024 * 1024,
            new DefaultGlobalSubscriptionRegistry(),
            "node-1",
            cmd -> 1L,
            (topic, payload, qos, targetPlans) -> {
            },
            AdminReporter.NOOP,
            "default",
            "",
            2,
            false,
            1000,
            new BrokerRateLimitConfig(false, 0, false, 0, "", false, 0, 0, "", 60, 300)
        );
        brokerHandler.setRuleEngine(ruleEngine);
        LogTraceManager logTraceManager = new LogTraceManager();
        brokerHandler.setLogTraceManager(logTraceManager);

        GracefulDrainController drainController = new GracefulDrainController(sessionRegistry, brokerHandler, null);
        BrokerMetricsRegistry metricsRegistry = new BrokerMetricsRegistry(
            "node-1",
            "CORE",
            connectionMetrics,
            sessionRegistry,
            inMemoryRetained,
            brokerHandler::securityPipelineMetricsSnapshot,
            membershipRegistry,
            ruleEngine,
            drainController
        );
        AdminApiV2Router apiV2Router = new AdminApiV2Router(
            "node-1",
            "CORE",
            "127.0.0.1",
            connectionMetrics,
            sessionRegistry,
            membershipRegistry,
            ruleEngine,
            brokerHandler,
            drainController
        );
        apiV2Router.setSubscriptionRegistry(subscriptionRegistry);
        apiV2Router.setRetainedMessageStore(inMemoryRetained);
        apiV2Router.setLogTraceManager(logTraceManager);
        apiV2Router.setWebsocketEndpoint(8083, "/mqtt");

        AdminAuthRuntime authRuntime = new AdminAuthRuntime(new AdminAuthRuntime.Config("admin", "secret", "super_admin"));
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
            sessionRegistry,
            subscriptionRegistry,
            connectionMetrics,
            brokerHandler::securityPipelineMetricsSnapshot,
            new EmbeddedAdminStateStore(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null
        );
        metricsRegistry.bindClusterForwardMetrics(
            () -> new BrokerMetricsRegistry.ClusterForwardMetricsSnapshot(42L, 3L, 5));
        server.setMetricsRegistry(metricsRegistry);
        server.setDrainController(drainController);
        server.setApiV2Router(apiV2Router);
        server.setEndpointsReady(false);
        server.start();

        EmbeddedChannel mqtt5Client = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        EmbeddedChannel rejectedClient = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        try {
            String base = "http://127.0.0.1:" + server.boundPort();
            String basicAuth = "Basic " + Base64.getEncoder().encodeToString("admin:secret".getBytes(StandardCharsets.UTF_8));
            HttpClient http = HttpClient.newHttpClient();

            // 1. Probes (unauthenticated): STARTING before endpoints bind, READY after
            HttpResponse<String> healthz = http.send(HttpRequest.newBuilder(URI.create(base + "/healthz")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, healthz.statusCode());
            HttpResponse<String> startingReadyz = http.send(HttpRequest.newBuilder(URI.create(base + "/readyz")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(503, startingReadyz.statusCode());
            assertTrue(startingReadyz.body().contains("STARTING"));

            server.setEndpointsReady(true);
            HttpResponse<String> readyz = http.send(HttpRequest.newBuilder(URI.create(base + "/readyz")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, readyz.statusCode());
            assertTrue(readyz.body().contains("READY"));

            // 2. Prometheus /metrics (verify strong references survive GC and never report NaN)
            System.gc();
            Thread.sleep(50L);
            HttpResponse<String> metrics = http.send(HttpRequest.newBuilder(URI.create(base + "/metrics")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, metrics.statusCode());
            assertTrue(metrics.body().contains("jmqx_connections_active"));
            assertTrue(metrics.body().contains("jmqx_sessions_active"));
            assertTrue(metrics.body().contains("jmqx_rules_count"));
            assertTrue(metrics.body().contains("jmqx_cluster_forward_dispatched"));
            assertTrue(metrics.body().contains("42.0"), "cluster forward dispatched gauge should survive GC and equal 42.0");
            assertFalse(metrics.body().contains("jmqx_cluster_forward_dispatched{node=\"node-1\",role=\"CORE\"} NaN"));
            assertTrue(metrics.body().contains("jmqx_cluster_forward_dropped"));
            assertTrue(metrics.body().contains("jmqx_cluster_forward_queue_size"));
            assertTrue(metrics.body().contains("jvm_memory_used_bytes"));

            // 3. API v2 requires auth
            HttpResponse<String> unauth = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/status")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(401, unauth.statusCode());

            HttpResponse<String> status = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/status")).header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, status.statusCode());
            assertTrue(status.body().contains("\"nodeId\":\"node-1\""));
            assertTrue(status.body().contains("\"activeSubscriptions\":"));
            assertTrue(status.body().contains("\"retainedCount\":"));
            assertTrue(status.body().contains("\"inboundBytes\":512"));
            assertTrue(status.body().contains("\"outboundBytes\":0"));
            assertTrue(status.body().contains("\"uptimeMs\":"));
            assertTrue(status.body().contains("\"activeTraces\":0"));
            assertTrue(status.body().contains("\"websocketPort\":8083"));

            HttpResponse<String> members = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/cluster/members")).header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, members.statusCode());
            assertTrue(members.body().contains("node-1"));

            // 3b. Subscriptions & retained messages via API v2
            inMemoryRetained.saveOrRemove(new RetainedMessage(
                "factory/line1/status",
                "{\"ok\":true}".getBytes(StandardCharsets.UTF_8),
                1,
                true
            ));
            HttpResponse<String> retainedList = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/retained"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, retainedList.statusCode());
            assertTrue(retainedList.body().contains("\"total\":1"));
            assertTrue(retainedList.body().contains("\"topic\":\"factory/line1/status\""));
            assertTrue(retainedList.body().contains("\"payloadSize\":11"));
            assertTrue(retainedList.body().contains("\"payloadText\":\"{\\\"ok\\\":true}\""));

            HttpResponse<String> retainedDel = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/retained/delete"))
                .header("Authorization", basicAuth)
                .POST(HttpRequest.BodyPublishers.ofString("{\"topic\":\"factory/line1/status\"}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, retainedDel.statusCode());
            HttpResponse<String> retainedAfter = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/retained"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, retainedAfter.statusCode());
            assertTrue(retainedAfter.body().contains("\"total\":0"));

            // 4. Rules CRUD via API v2
            String badRule = "{\"id\":\"r-bad\",\"sql\":\"INVALID SQL\"}";
            HttpResponse<String> badResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/rules"))
                .header("Authorization", basicAuth)
                .POST(HttpRequest.BodyPublishers.ofString(badRule)).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(400, badResp.statusCode());

            String goodRule = "{\"id\":\"r1\",\"sql\":\"SELECT clientid, payload.temp AS t FROM \\\"s/+\\\" WHERE payload.temp > 50\",\"enabled\":true,\"sinks\":[{\"id\":\"l1\",\"type\":\"log\"}]}";
            HttpResponse<String> goodResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/rules"))
                .header("Authorization", basicAuth)
                .POST(HttpRequest.BodyPublishers.ofString(goodRule)).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, goodResp.statusCode());

            HttpResponse<String> listResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/rules"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, listResp.statusCode());
            assertTrue(listResp.body().contains("\"id\":\"r1\""));

            HttpResponse<String> delResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/rules/r1"))
                .header("Authorization", basicAuth).DELETE().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, delResp.statusCode());
            assertTrue(ruleEngine.listRules().isEmpty());

            // 4b. Log Trace lifecycle via API v2
            String createTraceJson = "{\"name\":\"trace-drain-c1\",\"type\":\"clientid\",\"filter\":\"drain-c1\",\"durationMinutes\":10,\"payloadFormat\":\"text\"}";
            HttpResponse<String> createTraceResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/traces"))
                .header("Authorization", basicAuth)
                .POST(HttpRequest.BodyPublishers.ofString(createTraceJson)).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, createTraceResp.statusCode());
            assertTrue(createTraceResp.body().contains("\"status\":\"running\""));

            HttpResponse<String> listTracesResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/traces"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, listTracesResp.statusCode());
            assertTrue(listTracesResp.body().contains("\"name\":\"trace-drain-c1\""));

            // 5. Graceful drain: connect MQTT 5.0 client, trigger drain, verify DISCONNECT(0x8B), /readyz=503, new CONNECT refused
            brokerHandler.onMessage(mqtt5Client.pipeline().firstContext(), MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId("drain-c1")
                .cleanSession(true)
                .build());
            MqttConnAckMessage connAck = mqtt5Client.readOutbound();
            assertNotNull(connAck);
            assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, connAck.variableHeader().connectReturnCode());

            subscriptionRegistry.subscribeAndCheckFirst("drain-c1", "sensors/+/temp", 1);
            subscriptionRegistry.subscribeAndCheckFirst("drain-c1", "$share/g1/devices/#", 0);
            HttpResponse<String> subsAll = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/subscriptions"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, subsAll.statusCode());
            assertTrue(subsAll.body().contains("\"total\":2"));
            assertTrue(subsAll.body().contains("\"sharedGroup\":\"g1\""));
            assertTrue(subsAll.body().contains("\"topic\":\"sensors/+/temp\""));

            HttpResponse<String> subsFiltered = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/subscriptions?topic=sensors"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, subsFiltered.statusCode());
            assertTrue(subsFiltered.body().contains("\"total\":1"));
            assertTrue(subsFiltered.body().contains("\"topic\":\"sensors/+/temp\""));

            HttpResponse<String> traceLogsResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/traces/trace-drain-c1/logs"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, traceLogsResp.statusCode());
            assertTrue(traceLogsResp.body().contains("mqtt_connected"));

            HttpResponse<String> traceDownloadResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/traces/trace-drain-c1/download"))
                .header("Authorization", basicAuth).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, traceDownloadResp.statusCode());
            assertTrue(traceDownloadResp.body().contains("trace-drain-c1.log"));

            HttpResponse<String> traceStopResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/traces/trace-drain-c1/stop"))
                .header("Authorization", basicAuth)
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, traceStopResp.statusCode());

            HttpResponse<String> traceDelResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/traces/trace-drain-c1"))
                .header("Authorization", basicAuth).DELETE().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, traceDelResp.statusCode());

            HttpResponse<String> drainResp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v2/node/drain"))
                .header("Authorization", basicAuth)
                .POST(HttpRequest.BodyPublishers.ofString("{\"ratePerSecond\":1000}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, drainResp.statusCode());

            HttpResponse<String> readyzDraining = http.send(HttpRequest.newBuilder(URI.create(base + "/readyz")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(503, readyzDraining.statusCode());

            long deadline = System.currentTimeMillis() + 3000L;
            while (System.currentTimeMillis() < deadline && mqtt5Client.isOpen()) {
                Thread.sleep(20L);
            }
            assertFalse(mqtt5Client.isOpen());
            MqttMessage disc = mqtt5Client.readOutbound();
            assertNotNull(disc);
            assertEquals(MqttMessageType.DISCONNECT, disc.fixedHeader().messageType());
            MqttReasonCodeAndPropertiesVariableHeader discHeader = (MqttReasonCodeAndPropertiesVariableHeader) disc.variableHeader();
            assertEquals((byte) 0x8B, discHeader.reasonCode());

            brokerHandler.onMessage(rejectedClient.pipeline().firstContext(), MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_5)
                .clientId("drain-c2")
                .cleanSession(true)
                .build());
            MqttConnAckMessage rejectedAck = rejectedClient.readOutbound();
            assertNotNull(rejectedAck);
            assertEquals(MqttConnectReturnCode.CONNECTION_REFUSED_SERVER_UNAVAILABLE_5, rejectedAck.variableHeader().connectReturnCode());
        } finally {
            server.stop();
            metricsRegistry.close();
            ruleEngine.close();
            brokerHandler.shutdown();
            mqtt5Client.finishAndReleaseAll();
            rejectedClient.finishAndReleaseAll();
        }
    }
}
