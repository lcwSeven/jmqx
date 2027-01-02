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

package com.jmqx.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerPropertiesTest {

    @Test
    void shouldExposeExpectedDefaults() {
        BrokerProperties props = new BrokerProperties();
        assertEquals("localhost", props.getHost());
        assertEquals(1883, props.getPort());
        assertFalse(props.isMqttsEnabled());
        assertEquals("0.0.0.0", props.getMqttsHost());
        assertEquals(8883, props.getMqttsPort());
        assertEquals(1, props.getBossThreads());
        assertEquals(0, props.getWorkerThreads());
        assertEquals(120, props.getReaderIdleSeconds());
        assertEquals(2, props.getMaxQos());
        assertFalse(props.isPublishNoLocalEnabled());
        assertEquals(604800L, props.getPersistentSessionExpirySeconds());
        assertEquals(1024 * 1024, props.getMaxWillPayloadBytes());
        assertEquals(1000, props.getMaxSubscriptionsPerClient());
        assertTrue(props.isWebsocketEnabled());
        assertEquals("0.0.0.0", props.getWebsocketHost());
        assertEquals(8083, props.getWebsocketPort());
        assertEquals("/mqtt", props.getWebsocketPath());
        assertFalse(props.isWssEnabled());
        assertEquals("0.0.0.0", props.getWssHost());
        assertEquals(8084, props.getWssPort());
        assertEquals("/mqtt", props.getWssPath());
        assertEquals("", props.getTlsCertChainFile());
        assertEquals("", props.getTlsPrivateKeyFile());
        assertEquals("", props.getTlsPrivateKeyPassword());
        assertFalse(props.isRateLimitClientIdEnabled());
        assertEquals(0, props.getRateLimitClientIdPerSecond());
        assertFalse(props.isRateLimitIpEnabled());
        assertEquals(0, props.getRateLimitIpPerSecond());
        assertEquals("fixed_window", props.getRateLimitPublishStrategy());
        assertFalse(props.isRateLimitConnectEnabled());
        assertEquals(0, props.getRateLimitConnectGlobalPerSecond());
        assertEquals(0, props.getRateLimitConnectIpPerSecond());
        assertEquals("fixed_window", props.getRateLimitConnectStrategy());
        assertEquals(60, props.getRateLimitCleanupIntervalSeconds());
        assertEquals(300, props.getRateLimitIdleSeconds());
    }

    @Test
    void shouldUpdateAllPropertiesViaSetters() {
        BrokerProperties props = new BrokerProperties();
        props.setHost("0.0.0.0");
        props.setPort(11883);
        props.setMqttsEnabled(true);
        props.setMqttsHost("127.0.0.1");
        props.setMqttsPort(18883);
        props.setBossThreads(2);
        props.setWorkerThreads(8);
        props.setReaderIdleSeconds(90);
        props.setMaxQos(1);
        props.setPublishNoLocalEnabled(true);
        props.setPersistentSessionExpirySeconds(3600L);
        props.setMaxWillPayloadBytes(4096);
        props.setMaxSubscriptionsPerClient(250);
        props.setWebsocketEnabled(false);
        props.setWebsocketHost("127.0.0.1");
        props.setWebsocketPort(18083);
        props.setWebsocketPath("/ws");
        props.setWssEnabled(true);
        props.setWssHost("127.0.0.1");
        props.setWssPort(18084);
        props.setWssPath("/wss");
        props.setTlsCertChainFile("/etc/jmqx/cert.pem");
        props.setTlsPrivateKeyFile("/etc/jmqx/key.pem");
        props.setTlsPrivateKeyPassword("secret");
        props.setRateLimitClientIdEnabled(true);
        props.setRateLimitClientIdPerSecond(500);
        props.setRateLimitIpEnabled(true);
        props.setRateLimitIpPerSecond(2000);
        props.setRateLimitPublishStrategy("token_bucket");
        props.setRateLimitConnectEnabled(true);
        props.setRateLimitConnectGlobalPerSecond(10000);
        props.setRateLimitConnectIpPerSecond(100);
        props.setRateLimitConnectStrategy("sliding_window");
        props.setRateLimitCleanupIntervalSeconds(30);
        props.setRateLimitIdleSeconds(600);

        assertEquals("0.0.0.0", props.getHost());
        assertEquals(11883, props.getPort());
        assertTrue(props.isMqttsEnabled());
        assertEquals("127.0.0.1", props.getMqttsHost());
        assertEquals(18883, props.getMqttsPort());
        assertEquals(2, props.getBossThreads());
        assertEquals(8, props.getWorkerThreads());
        assertEquals(90, props.getReaderIdleSeconds());
        assertEquals(1, props.getMaxQos());
        assertTrue(props.isPublishNoLocalEnabled());
        assertEquals(3600L, props.getPersistentSessionExpirySeconds());
        assertEquals(4096, props.getMaxWillPayloadBytes());
        assertEquals(250, props.getMaxSubscriptionsPerClient());
        assertFalse(props.isWebsocketEnabled());
        assertEquals("127.0.0.1", props.getWebsocketHost());
        assertEquals(18083, props.getWebsocketPort());
        assertEquals("/ws", props.getWebsocketPath());
        assertTrue(props.isWssEnabled());
        assertEquals("127.0.0.1", props.getWssHost());
        assertEquals(18084, props.getWssPort());
        assertEquals("/wss", props.getWssPath());
        assertEquals("/etc/jmqx/cert.pem", props.getTlsCertChainFile());
        assertEquals("/etc/jmqx/key.pem", props.getTlsPrivateKeyFile());
        assertEquals("secret", props.getTlsPrivateKeyPassword());
        assertTrue(props.isRateLimitClientIdEnabled());
        assertEquals(500, props.getRateLimitClientIdPerSecond());
        assertTrue(props.isRateLimitIpEnabled());
        assertEquals(2000, props.getRateLimitIpPerSecond());
        assertEquals("token_bucket", props.getRateLimitPublishStrategy());
        assertTrue(props.isRateLimitConnectEnabled());
        assertEquals(10000, props.getRateLimitConnectGlobalPerSecond());
        assertEquals(100, props.getRateLimitConnectIpPerSecond());
        assertEquals("sliding_window", props.getRateLimitConnectStrategy());
        assertEquals(30, props.getRateLimitCleanupIntervalSeconds());
        assertEquals(600, props.getRateLimitIdleSeconds());
    }
}
