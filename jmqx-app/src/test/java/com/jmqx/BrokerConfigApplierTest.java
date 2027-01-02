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

import com.jmqx.acl.AclProperties;
import com.jmqx.admin.embedded.EmbeddedAdminStateStore;
import com.jmqx.auth.AuthProperties;
import com.jmqx.bridge.BridgeProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerConfigApplierTest {

    @Test
    void shouldSplitCommaListsAndNormalizePluginChains() {
        assertTrue(BrokerConfigApplier.splitCommaList(null).isEmpty());
        assertTrue(BrokerConfigApplier.splitCommaList(" , ").isEmpty());
        assertEquals(List.of("kafka", "mysql"), BrokerConfigApplier.splitCommaList(" kafka , , mysql "));

        assertEquals(
            List.of("built_in_database", "redis"),
            BrokerConfigApplier.normalizePluginList(List.of(" Built_In_Database ", "allow_all", "ALLOW_ALL", "redis", " "))
        );
        assertTrue(BrokerConfigApplier.normalizePluginList(null).isEmpty());
    }

    @Test
    void shouldBuildInitialSecurityAndBridgeConfigsFromProperties() {
        AuthProperties authProperties = new AuthProperties();
        authProperties.setChain("built_in_database,redis");
        authProperties.setCacheMillis(5000);
        AclProperties aclProperties = new AclProperties();
        aclProperties.setChain("file");
        aclProperties.setDefaultAllow(false);
        aclProperties.setCacheMillis(3000);

        EmbeddedAdminStateStore.SecurityConfig security =
            BrokerConfigApplier.buildInitialSecurityConfig(authProperties, aclProperties);
        assertTrue(security.authEnabled());
        assertEquals(List.of("built_in_database", "redis"), security.authChain());
        assertTrue(security.aclEnabled());
        assertEquals(List.of("file"), security.aclChain());
        assertFalse(security.aclDefaultAllow());
        assertEquals(5000L, security.cacheTtlMs());

        BridgeProperties bridgeProperties = new BridgeProperties();
        bridgeProperties.setEnabled(true);
        bridgeProperties.setTypes("kafka,mysql");
        bridgeProperties.setTopicFilters("sensors/#,alerts/+");
        bridgeProperties.setKafkaTopic("mqtt-events");

        EmbeddedAdminStateStore.BridgeConfig bridge = BrokerConfigApplier.buildInitialBridgeConfig(bridgeProperties);
        assertTrue(bridge.enabled());
        assertTrue(bridge.kafka().enabled());
        assertFalse(bridge.rocketmq().enabled());
        assertTrue(bridge.mysql().enabled());
        assertEquals("mqtt-events", bridge.kafka().topic());
        assertEquals(List.of("sensors/#", "alerts/+"), bridge.topicFilters());
    }

    @Test
    void shouldParseGlobalRouteSnapshotTopicKeys() {
        BrokerClusterBootstrap.ParsedTopicKey normal = BrokerClusterBootstrap.ParsedTopicKey.parse("n|sensors/#");
        assertNotNull(normal);
        assertEquals("sensors/#", normal.topicFilter());
        assertNull(normal.sharedGroup());

        BrokerClusterBootstrap.ParsedTopicKey shared = BrokerClusterBootstrap.ParsedTopicKey.parse("s|group1|alerts/+");
        assertNotNull(shared);
        assertEquals("alerts/+", shared.topicFilter());
        assertEquals("group1", shared.sharedGroup());

        assertNull(BrokerClusterBootstrap.ParsedTopicKey.parse(null));
        assertNull(BrokerClusterBootstrap.ParsedTopicKey.parse(""));
        assertNull(BrokerClusterBootstrap.ParsedTopicKey.parse("n|"));
        assertNull(BrokerClusterBootstrap.ParsedTopicKey.parse("s|missing-sep"));
        assertNull(BrokerClusterBootstrap.ParsedTopicKey.parse("s||topic"));
        assertNull(BrokerClusterBootstrap.ParsedTopicKey.parse("x|unknown"));
    }
}
