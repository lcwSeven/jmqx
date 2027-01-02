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

import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttDecoder;
import io.netty.handler.codec.mqtt.MqttEncoder;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishRouterTest {
    private static final Logger LOG = Logger.getLogger(PublishRouterTest.class.getName());

    @Test
    void shouldPreEncodeQos0FanOutForMixedMqtt311AndMqtt5ChannelsWithoutLeaks() {
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        LocalSubscriptionRegistry subs = new LocalSubscriptionRegistry();
        PublishRouter router = new PublishRouter(
            sessions,
            subs,
            new DefaultGlobalSubscriptionRegistry(),
            new SharedSubscriptionManager(),
            new BrokerInflightManager(Qos1InflightStore.NOOP, Qos2InflightStore.NOOP, LOG),
            (topic, payload, publishQos, targetPlans) -> {
            },
            "node-1",
            2,
            true,
            LOG
        );

        EmbeddedChannel ch311 = new EmbeddedChannel(MqttEncoder.INSTANCE);
        EmbeddedChannel ch5 = new EmbeddedChannel(MqttEncoder.INSTANCE);
        EmbeddedChannel pubCh = new EmbeddedChannel(MqttEncoder.INSTANCE);
        try {
            sessions.register(session("sub-311", ch311, MqttVersion.MQTT_3_1_1));
            sessions.register(session("sub-5", ch5, MqttVersion.MQTT_5));
            sessions.register(session("pub-self", pubCh, MqttVersion.MQTT_3_1_1));

            subs.subscribeAndCheckFirst("sub-311", "telemetry/v1", 0);
            subs.subscribeAndCheckFirst("sub-5", "telemetry/v1", 0);
            subs.subscribeAndCheckFirst("pub-self", "telemetry/v1", 0);

            assertTrue(router.hasAnySubscriber("telemetry/v1"));
            assertFalse(router.hasAnySubscriber("telemetry/none"));

            ByteBuf directBuf = Unpooled.directBuffer();
            directBuf.writeCharSequence("payload-zero-copy", StandardCharsets.UTF_8);
            RoutablePayload payload = RoutablePayload.retainSlice(directBuf);
            directBuf.release();

            try {
                router.routeMessage("pub-self", "telemetry/v1", payload, MqttQoS.AT_MOST_ONCE.value());
            } finally {
                payload.release();
            }
            assertEquals(0, directBuf.refCnt());

            // No-local suppresses loopback to publisher itself
            assertNull(pubCh.readOutbound());

            // Verify raw encoded MQTT 3.1.1 wire frame
            ByteBuf raw311 = ch311.readOutbound();
            assertNotNull(raw311);
            MqttPublishMessage decoded311 = decodeSinglePublish(raw311, MqttVersion.MQTT_3_1_1);
            assertEquals("telemetry/v1", decoded311.variableHeader().topicName());
            assertEquals("payload-zero-copy", decoded311.payload().toString(StandardCharsets.UTF_8));
            decoded311.release();
            assertEquals(0, raw311.refCnt());

            // Verify raw encoded MQTT 5.0 wire frame (includes mandatory Properties Length = 0 byte)
            ByteBuf raw5 = ch5.readOutbound();
            assertNotNull(raw5);
            MqttPublishMessage decoded5 = decodeSinglePublish(raw5, MqttVersion.MQTT_5);
            assertEquals("telemetry/v1", decoded5.variableHeader().topicName());
            assertEquals("payload-zero-copy", decoded5.payload().toString(StandardCharsets.UTF_8));
            decoded5.release();
            assertEquals(0, raw5.refCnt());
        } finally {
            ch311.finishAndReleaseAll();
            ch5.finishAndReleaseAll();
            pubCh.finishAndReleaseAll();
        }
    }

    @Test
    void shouldDeliverSharedSubscriptionToExactlyOneLocalMember() {
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        LocalSubscriptionRegistry subs = new LocalSubscriptionRegistry();
        SharedSubscriptionManager sharedManager = new SharedSubscriptionManager();
        PublishRouter router = new PublishRouter(
            sessions,
            subs,
            new DefaultGlobalSubscriptionRegistry(),
            sharedManager,
            new BrokerInflightManager(Qos1InflightStore.NOOP, Qos2InflightStore.NOOP, LOG),
            (topic, payload, publishQos, targetPlans) -> {
            },
            "node-1",
            2,
            true,
            LOG
        );

        EmbeddedChannel ch1 = new EmbeddedChannel();
        EmbeddedChannel ch2 = new EmbeddedChannel();
        try {
            sessions.register(session("w1", ch1, MqttVersion.MQTT_3_1_1));
            sessions.register(session("w2", ch2, MqttVersion.MQTT_3_1_1));
            sharedManager.register("workers", "w1");
            sharedManager.register("workers", "w2");
            subs.subscribeAndCheckFirst("w1", "$share/workers/jobs/+", 0);
            subs.subscribeAndCheckFirst("w2", "$share/workers/jobs/+", 0);

            Map<String, Integer> received = new HashMap<>();
            for (int i = 0; i < 6; i++) {
                RoutablePayload payload = RoutablePayload.fromBytes(("job-" + i).getBytes(StandardCharsets.UTF_8));
                try {
                    router.routeMessage("producer", "jobs/a", payload, 0);
                } finally {
                    payload.release();
                }
            }
            while (!ch1.outboundMessages().isEmpty()) {
                MqttPublishMessage msg = ch1.readOutbound();
                msg.release();
                received.merge("w1", 1, Integer::sum);
            }
            while (!ch2.outboundMessages().isEmpty()) {
                MqttPublishMessage msg = ch2.readOutbound();
                msg.release();
                received.merge("w2", 1, Integer::sum);
            }
            assertEquals(3, received.get("w1"));
            assertEquals(3, received.get("w2"));

            // Also verify onClusterPublish honors sharedGroups filter
            router.onClusterPublish("jobs/a", "remote-job".getBytes(StandardCharsets.UTF_8), 0, false, Set.of("workers"));
            int remoteCount = ch1.outboundMessages().size() + ch2.outboundMessages().size();
            assertEquals(1, remoteCount);
        } finally {
            ch1.finishAndReleaseAll();
            ch2.finishAndReleaseAll();
        }
    }

    @Test
    void shouldReplayARetainedMessageAtTheGrantedQosWithRetainSet() {
        LocalSessionRegistry sessions = new LocalSessionRegistry();
        LocalSubscriptionRegistry subs = new LocalSubscriptionRegistry();
        BrokerInflightManager inflightManager = new BrokerInflightManager(Qos1InflightStore.NOOP, Qos2InflightStore.NOOP, LOG);
        PublishRouter router = new PublishRouter(
            sessions, subs, new DefaultGlobalSubscriptionRegistry(), new SharedSubscriptionManager(), inflightManager,
            (topic, payload, publishQos, targetPlans) -> {
            }, "node-1", 2, false, LOG
        );
        EmbeddedChannel subscriber = new EmbeddedChannel(MqttEncoder.INSTANCE);
        try {
            sessions.register(session("sub-5", subscriber, MqttVersion.MQTT_5));
            subs.subscribeAndCheckFirst("sub-5", "retained/#", 1);

            // MQTT-3.8.3-4: min(publication QoS 2, granted QoS 1) and RETAIN = 1 on a retained replay.
            router.replayRetained("sub-5", new RetainedMessage("retained/a", "x".getBytes(StandardCharsets.UTF_8), 2, true));
            router.replayRetained("sub-5", new RetainedMessage("retained/b", "y".getBytes(StandardCharsets.UTF_8), 0, true));

            MqttPublishMessage qos1 = decodeSinglePublish(subscriber.readOutbound(), MqttVersion.MQTT_3_1_1);
            assertEquals(MqttQoS.AT_LEAST_ONCE, qos1.fixedHeader().qosLevel());
            assertTrue(qos1.fixedHeader().isRetain());
            assertEquals("retained/a", qos1.variableHeader().topicName());
            MqttPublishMessage qos0 = decodeSinglePublish(subscriber.readOutbound(), MqttVersion.MQTT_3_1_1);
            assertEquals(MqttQoS.AT_MOST_ONCE, qos0.fixedHeader().qosLevel());
            assertTrue(qos0.fixedHeader().isRetain());
            assertNull(subscriber.readOutbound());
        } finally {
            subscriber.close();
            inflightManager.close();
        }
    }

    private static MqttPublishMessage decodeSinglePublish(ByteBuf rawFrame, MqttVersion version) {
        EmbeddedChannel decoder = new EmbeddedChannel(new MqttDecoder(), MqttEncoder.INSTANCE);
        try {
            if (version == MqttVersion.MQTT_5) {
                EmbeddedChannel enc = new EmbeddedChannel(MqttEncoder.INSTANCE);
                try {
                    enc.writeOutbound(MqttMessageBuilders.connect()
                        .protocolVersion(MqttVersion.MQTT_5)
                        .clientId("dec-v5")
                        .build());
                    ByteBuf connectBuf = enc.readOutbound();
                    decoder.writeInbound(connectBuf);
                    decoder.readInbound();
                } finally {
                    enc.finishAndReleaseAll();
                }
            }
            decoder.writeInbound(rawFrame);
            return decoder.readInbound();
        } finally {
            decoder.finish();
        }
    }

    private static ClientSession session(String clientId, EmbeddedChannel channel, MqttVersion version) {
        return new ClientSession(clientId, channel, "mqtt", true, 0L, clientId, "127.0.0.1", 60, false, Instant.now(), version);
    }
}
