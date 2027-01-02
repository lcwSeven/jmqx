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
import com.jmqx.rule.RuleEngine;
import com.jmqx.rule.RuleMessage;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.transport.ConnectionMetrics;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleSinkSpiTest {

    @Test
    void shouldLoadCustomRuleSinkPluginViaServiceLoaderFromApiV2() throws Exception {
        TestSpiRuleSinkPlugin.reset(1);
        LocalSessionRegistry sessionRegistry = new LocalSessionRegistry();
        RuleEngine ruleEngine = new RuleEngine();
        try {
            AdminApiV2Router router = new AdminApiV2Router(
                "node-1",
                "core",
                "127.0.0.1",
                new ConnectionMetrics(),
                sessionRegistry,
                new ClusterMembershipRegistry(),
                ruleEngine,
                null,
                new GracefulDrainController(sessionRegistry, null, null)
            );
            AtomicInteger status = new AtomicInteger();
            String body = """
                {
                  "id": "spi_rule",
                  "sql": "SELECT payload.temp AS temp, clientid FROM \\"sensors/+/data\\" WHERE payload.temp > 25",
                  "enabled": true,
                  "sinks": [
                    { "id": "s1", "type": "spi-capture", "tag": "custom" }
                  ]
                }
                """;
            assertTrue(router.tryHandle("POST", "/api/v2/rules", Map.of(), body, (code, json) -> status.set(code)));
            assertEquals(200, status.get());
            assertEquals("custom", TestSpiRuleSinkPlugin.lastConfig.get("tag"));

            ruleEngine.onPublish(new RuleMessage(
                "dev-1",
                "user-1",
                "sensors/room-1/data",
                "{\"temp\":31.5}".getBytes(StandardCharsets.UTF_8),
                1,
                false,
                System.currentTimeMillis(),
                Map.of()
            ));

            assertTrue(TestSpiRuleSinkPlugin.latch.await(5, TimeUnit.SECONDS), "SPI rule sink should receive event");
            assertEquals(1, TestSpiRuleSinkPlugin.EVENTS.size());
            assertEquals("spi_rule", TestSpiRuleSinkPlugin.EVENTS.get(0).ruleId());
            assertEquals(31.5, TestSpiRuleSinkPlugin.EVENTS.get(0).data().get("temp"));
        } finally {
            ruleEngine.close();
        }
        assertTrue(TestSpiRuleSinkPlugin.CLOSED.get());
    }
}
