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

package com.jmqx.broker.core;

import io.netty.handler.codec.mqtt.MqttProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MqttProtocolSupportTest {

    @Test
    void shouldClampNormalizedQosWithinMqttBounds() {
        assertEquals(0, MqttProtocolSupport.normalizeQos(-1));
        assertEquals(0, MqttProtocolSupport.normalizeQos(0));
        assertEquals(1, MqttProtocolSupport.normalizeQos(1));
        assertEquals(2, MqttProtocolSupport.normalizeQos(2));
        assertEquals(2, MqttProtocolSupport.normalizeQos(99));
    }

    @Test
    void shouldIdentifyForbiddenAndDashboardTopics() {
        assertTrue(MqttProtocolSupport.isClientPublishForbidden("$SYS/broker/clients"));
        assertTrue(MqttProtocolSupport.isClientPublishForbidden("$share/g1/sensors/a"));
        assertFalse(MqttProtocolSupport.isClientPublishForbidden("sensors/temp"));
        assertFalse(MqttProtocolSupport.isClientPublishForbidden(null));

        assertTrue(MqttProtocolSupport.isDashboardSession("admin-1234", true));
        assertFalse(MqttProtocolSupport.isDashboardSession("admin-1234", false));
        assertFalse(MqttProtocolSupport.isDashboardSession("device-1", true));

        assertTrue(MqttProtocolSupport.isDashboardFeedTopic("$SYS/dashboard/metrics"));
        assertFalse(MqttProtocolSupport.isDashboardFeedTopic("$SYS/other"));
        assertFalse(MqttProtocolSupport.isDashboardFeedTopic(null));
    }

    @Test
    void shouldParseBridgeTopicFilters() {
        assertTrue(MqttProtocolSupport.parseBridgeTopicFilters(null).isEmpty());
        assertTrue(MqttProtocolSupport.parseBridgeTopicFilters("   ").isEmpty());
        assertEquals(
            List.of("sensors/#", "alerts/+", "factory/line1"),
            MqttProtocolSupport.parseBridgeTopicFilters(" sensors/# , , alerts/+ , factory/line1 ")
        );
    }

    @Test
    void shouldFilterForwardablePublishPropertiesAndExtractUserProperties() {
        MqttProperties source = new MqttProperties();
        source.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.TOPIC_ALIAS.value(), 7));
        source.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL.value(), 60));
        source.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.PAYLOAD_FORMAT_INDICATOR.value(), 1));
        source.add(new MqttProperties.StringProperty(MqttProperties.MqttPropertyType.CONTENT_TYPE.value(), "application/json"));
        source.add(new MqttProperties.StringProperty(MqttProperties.MqttPropertyType.RESPONSE_TOPIC.value(), "reply/a"));
        source.add(new MqttProperties.BinaryProperty(
            MqttProperties.MqttPropertyType.CORRELATION_DATA.value(), "cid".getBytes(StandardCharsets.UTF_8)
        ));
        source.add(new MqttProperties.UserProperty("env", "prod"));
        source.add(new MqttProperties.UserProperty("region", "ap-east"));

        MqttProperties forwarded = MqttProtocolSupport.extractForwardablePublishProperties(source);
        assertNull(forwarded.getProperty(MqttProperties.MqttPropertyType.TOPIC_ALIAS.value()));
        assertNull(forwarded.getProperty(MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL.value()));
        assertNotNull(forwarded.getProperty(MqttProperties.MqttPropertyType.PAYLOAD_FORMAT_INDICATOR.value()));
        assertNotNull(forwarded.getProperty(MqttProperties.MqttPropertyType.CONTENT_TYPE.value()));
        assertNotNull(forwarded.getProperty(MqttProperties.MqttPropertyType.RESPONSE_TOPIC.value()));
        assertNotNull(forwarded.getProperty(MqttProperties.MqttPropertyType.CORRELATION_DATA.value()));

        Map<String, String> userMap = MqttProtocolSupport.extractUserPropertyMap(forwarded);
        assertEquals(Map.of("env", "prod", "region", "ap-east"), userMap);
        assertTrue(MqttProtocolSupport.extractUserPropertyMap(MqttProperties.NO_PROPERTIES).isEmpty());
    }

    @Test
    void shouldExecuteSequencerTasksInArrivalOrderEvenAfterFailures() throws Exception {
        MqttProtocolSupport.ChannelTaskSequencer sequencer = new MqttProtocolSupport.ChannelTaskSequencer();
        assertTrue(sequencer.isIdle());

        List<String> order = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> gate = new CompletableFuture<>();
        CountDownLatch allDone = new CountDownLatch(3);

        sequencer.submit(() -> gate.thenRun(() -> {
            order.add("first");
            allDone.countDown();
        }));
        sequencer.submit(() -> {
            order.add("second-fails");
            allDone.countDown();
            return CompletableFuture.failedFuture(new IllegalStateException("boom"));
        });
        sequencer.submit(() -> {
            order.add("third");
            allDone.countDown();
            return CompletableFuture.completedFuture(null);
        });

        assertFalse(sequencer.isIdle());
        gate.complete(null);
        assertTrue(allDone.await(3, TimeUnit.SECONDS));
        assertEquals(List.of("first", "second-fails", "third"), order);

        long deadline = System.currentTimeMillis() + 1000L;
        while (System.currentTimeMillis() < deadline && !sequencer.isIdle()) {
            Thread.sleep(5L);
        }
        assertTrue(sequencer.isIdle());
    }
}
