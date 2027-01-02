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

package com.jmqx.examples.spi;

import com.jmqx.spi.BrokerHookRegistry;
import com.jmqx.spi.BrokerLifecycleHook;
import com.jmqx.spi.ClientConnectedEvent;
import com.jmqx.spi.ClientDisconnectedEvent;
import com.jmqx.spi.MessagePublishedEvent;
import com.jmqx.spi.RuleSinkPlugin;
import com.jmqx.spi.SpiRuleActionEvent;
import com.jmqx.spi.SpiRuleSink;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpiPluginDemoTest {

    @Test
    void shouldDiscoverAndInvokeAuditLifecycleHook() {
        try (BrokerHookRegistry registry = BrokerHookRegistry.loadFromServiceLoader()) {
            BrokerLifecycleHook hook = registry.hooks().stream()
                .filter(h -> "audit-lifecycle-hook".equals(h.name()))
                .findFirst()
                .orElse(null);
            assertNotNull(hook);
            assertTrue(hook instanceof AuditLifecycleHook);

            registry.fireClientConnected(new ClientConnectedEvent("c1", "alice", "127.0.0.1", "mqtt", "MQTT_5", true, 60, 1L));
            registry.fireMessagePublished(new MessagePublishedEvent(
                "c1", "alice", "devices/1/temp", "{\"temp\":32}".getBytes(StandardCharsets.UTF_8), 1, false, 2L
            ));
            registry.fireClientDisconnected(new ClientDisconnectedEvent("c1", "alice", "127.0.0.1", "mqtt", true, true, 3L));

            assertEquals(3L, ((AuditLifecycleHook) hook).eventCount());
        }
    }

    @Test
    void shouldDiscoverAndInvokeConsoleAlertRuleSinkPlugin() throws Exception {
        RuleSinkPlugin plugin = ServiceLoader.load(RuleSinkPlugin.class).stream()
            .map(ServiceLoader.Provider::get)
            .filter(p -> "console-alert".equals(p.type()))
            .findFirst()
            .orElse(null);
        assertNotNull(plugin);

        try (SpiRuleSink sink = plugin.create("s-demo", Map.of("prefix", "[DEMO]"))) {
            assertEquals("s-demo", sink.id());
            assertEquals("console-alert", sink.type());
            sink.writeBatch(List.of(new SpiRuleActionEvent(
                "high_temp", "devices/1/temp", "c1", Map.of("temp", 42), 100L
            )));
        }
    }
}
