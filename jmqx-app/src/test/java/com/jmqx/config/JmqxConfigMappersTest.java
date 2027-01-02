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

package com.jmqx.config;

import com.jmqx.common.BrokerProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JmqxConfigMappersTest {
    private static final String NO_LOCAL_KEY = "jmqx.broker.publish.noLocalEnabled";
    private static final String SNAPSHOT_INTERVAL_KEY = "jmqx.cluster.raft.snapshotIntervalSecs";

    @AfterEach
    void clearSystemProperties() {
        System.clearProperty(NO_LOCAL_KEY);
        System.clearProperty(SNAPSHOT_INTERVAL_KEY);
    }

    @Test
    void shouldLoadNoLocalPublishFlagFromDefaultConfig() {
        BrokerProperties properties = JmqxConfigMappers.loadBrokerProperties(JmqxConfig.loadDefault());

        // Off by default: broker-wide loopback suppression is not MQTT behavior.
        assertFalse(properties.isPublishNoLocalEnabled());
    }

    @Test
    void shouldAllowSystemPropertyToOverrideNoLocalPublishFlag() {
        System.setProperty(NO_LOCAL_KEY, "true");

        BrokerProperties properties = JmqxConfigMappers.loadBrokerProperties(JmqxConfig.loadDefault());

        assertTrue(properties.isPublishNoLocalEnabled());
    }

    @Test
    void shouldNormalizeAuthChainAndRemoveLegacyPlugins() {
        com.jmqx.auth.AuthProperties properties = new com.jmqx.auth.AuthProperties();
        properties.setChain(" allow_all , HTTP , file , redis ");

        List<String> chain = JmqxConfigMappers.resolveAuthChain(properties);

        assertEquals(List.of("http", "redis"), chain);
    }

    @Test
    void shouldDefaultRaftSnapshotIntervalTo1800AndAllowDisabling() {
        ClusterSettings defaults =
            JmqxConfigMappers.loadClusterSettings(JmqxConfig.loadDefault());
        assertEquals(1800, defaults.raftSnapshotIntervalSecs());

        System.setProperty(SNAPSHOT_INTERVAL_KEY, "0");
        ClusterSettings disabled =
            JmqxConfigMappers.loadClusterSettings(JmqxConfig.loadDefault());
        assertEquals(0, disabled.raftSnapshotIntervalSecs());
    }
}
