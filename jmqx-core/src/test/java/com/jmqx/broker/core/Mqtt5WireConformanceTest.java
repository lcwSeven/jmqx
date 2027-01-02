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

import com.jmqx.acl.AllowAllAclAuthorizer;
import com.jmqx.admin.AdminReporter;
import com.jmqx.bridge.MessageBridge;
import com.jmqx.broker.ratelimit.BrokerRateLimitConfig;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.global.DefaultGlobalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.store.qos.Qos1InflightStore;
import com.jmqx.store.qos.Qos2InflightStore;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.will.WillMessageStore;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckVariableHeader;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttDecoder;
import io.netty.handler.codec.mqtt.MqttEncoder;
import io.netty.handler.codec.mqtt.MqttFixedHeader;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageIdVariableHeader;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPubReplyMessageVariableHeader;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttReasonCodeAndPropertiesVariableHeader;
import io.netty.handler.codec.mqtt.MqttSubAckMessage;
import io.netty.handler.codec.mqtt.MqttSubscriptionOption;
import io.netty.handler.codec.mqtt.MqttUnsubAckMessage;
import io.netty.handler.codec.mqtt.MqttVersion;
import io.netty.util.AttributeKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MQTT 5.0 wire-level checks: packets are encoded and decoded by the Netty codec around the broker
 * handler, so the assertions are on what a client actually sends and receives.
 */
class Mqtt5WireConformanceTest {
    private static final int MAX_PACKET_BYTES = 256 * 1024;
    private final MqttBrokerMessageHandler handler = newHandler();
    private final List<Wire> wires = new ArrayList<>();

    @AfterEach
    void closeChannels() {
        for (Wire wire : wires) {
            wire.close();
        }
    }

    @Test
    void shouldAssignAClientIdentifierWhenTheClientSendsNone() {
        Wire client = wire();
        client.send(MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_5)
            .clientId("")
            .cleanSession(true)
            .build());

        MqttConnAckVariableHeader connAck = connAckHeader(client);
        // MQTT-3.2.2.3.7: a zero-length client id with Clean Start gets a Server-assigned one.
        String assigned = (String) connAck.properties()
            .getProperty(MqttProperties.MqttPropertyType.ASSIGNED_CLIENT_IDENTIFIER.value()).value();
        assertFalse(assigned.isBlank());
        // MQTT-3.2.2.3.10: Topic Alias Maximum is advertised, so aliases below may be used.
        assertEquals(64, ((MqttProperties.IntegerProperty) connAck.properties()
            .getProperty(MqttProperties.MqttPropertyType.TOPIC_ALIAS_MAXIMUM.value())).value());
        // Default RECEIVE_MAXIMUM (65535) is omitted per MQTT 5.0 §3.2.2.3.3 to preserve Paho v5 1.2.5 interop.
        assertNull(connAck.properties().getProperty(MqttProperties.MqttPropertyType.RECEIVE_MAXIMUM.value()));
    }

    @Test
    void shouldHandleEmptyClientIdPerMqtt311Rules() {
        Wire cleanClient = wire(MqttVersion.MQTT_3_1_1);
        cleanClient.send(MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_3_1_1)
            .clientId("")
            .cleanSession(true)
            .build());
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, connAckHeader(cleanClient).connectReturnCode());

        Wire persistentClient = wire(MqttVersion.MQTT_3_1_1);
        persistentClient.send(MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_3_1_1)
            .clientId("")
            .cleanSession(false)
            .build());
        MqttConnAckVariableHeader rejected =
            (MqttConnAckVariableHeader) persistentClient.receive(MqttMessageType.CONNACK).variableHeader();
        assertEquals(
            MqttConnectReturnCode.CONNECTION_REFUSED_IDENTIFIER_REJECTED,
            rejected.connectReturnCode()
        );
    }

    @Test
    void shouldAnswerPingReqWithPingRespAndRefuseASecondConnect() {
        Wire client = wire();
        connect(client, "ping-client");
        client.send(new MqttMessage(new MqttFixedHeader(MqttMessageType.PINGREQ, false, MqttQoS.AT_MOST_ONCE, false, 0)));
        assertEquals(MqttMessageType.PINGRESP, client.receive(MqttMessageType.PINGRESP).fixedHeader().messageType());

        // MQTT-3.1.0-2: a second CONNECT on an established connection is a protocol violation (0x82).
        client.send(connectPacket("ping-client"));
        MqttMessage reply = client.receive(MqttMessageType.DISCONNECT);
        assertEquals((byte) 0x82, ((MqttReasonCodeAndPropertiesVariableHeader) reply.variableHeader()).reasonCode());
        client.server.runPendingTasks();
        assertNull(client.receiveAny(), "no CONNACK may be sent for a second CONNECT");
        assertFalse(client.server.isOpen(), "the connection must be closed after a second CONNECT");
    }

    @Test
    void shouldEchoTheSubscriptionIdentifierAndGrantTheSubscriptionQos() {
        // (Retained replays are not covered here: retained messages reach the store through the replicated
        // metadata command, which this single-handler harness does not run.)
        Wire publisher = wire();
        connect(publisher, "sub-id-publisher");
        Wire subscriber = wire();
        connect(subscriber, "sub-id-subscriber");
        MqttProperties subProps = new MqttProperties();
        subProps.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER.value(), 42));
        subscriber.send(MqttMessageBuilders.subscribe()
            .messageId(1)
            .properties(subProps)
            .addSubscription("sensors/#", new MqttSubscriptionOption(
                MqttQoS.AT_LEAST_ONCE, false, false, MqttSubscriptionOption.RetainedHandlingPolicy.SEND_AT_SUBSCRIBE))
            .build());
        assertEquals(List.of(1), ((MqttSubAckMessage) subscriber.receive(MqttMessageType.SUBACK)).payload().grantedQoSLevels());

        publisher.send(publish("sensors/room1/temperature", MqttQoS.AT_LEAST_ONCE, 1, false, "21.5"));
        publisher.receive(MqttMessageType.PUBACK);

        // MQTT-3.3.4.3: the delivered PUBLISH carries the Subscription Identifier of the matching subscription.
        MqttPublishMessage delivered = (MqttPublishMessage) subscriber.receive(MqttMessageType.PUBLISH);
        assertEquals("sensors/room1/temperature", delivered.variableHeader().topicName());
        assertEquals(42, ((MqttProperties.IntegerProperty) delivered.variableHeader().properties()
            .getProperty(MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER.value())).value());
        assertEquals(1, delivered.fixedHeader().qosLevel().value(), "min(publish QoS 1, granted QoS 1)");
        assertEquals(1, delivered.variableHeader().packetId());
        assertEquals("21.5", payloadOf(delivered));
    }

    @Test
    void shouldNotEchoAPublishToANoLocalSubscriber() {
        Wire client = wire();
        connect(client, "no-local-client");
        client.send(MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription("noLocal/#", new MqttSubscriptionOption(
                MqttQoS.AT_MOST_ONCE, true, false, MqttSubscriptionOption.RetainedHandlingPolicy.SEND_AT_SUBSCRIBE))
            .build());
        client.receive(MqttMessageType.SUBACK);

        client.send(publish("noLocal/x", MqttQoS.AT_MOST_ONCE, 1, false, "own"));
        client.server.runPendingTasks();
        assertNull(client.receiveAny(), "MQTT-3.8.3-2: a No Local subscription must not receive the client's own publish");
    }

    @Test
    void shouldRefuseMalformedTopicFiltersInsteadOfStoringThemAsLiterals() {
        Wire client = wire();
        connect(client, "filters-client");
        client.send(MqttMessageBuilders.subscribe().messageId(1)
            .addSubscription(MqttQoS.AT_MOST_ONCE, "a/#/b")
            .addSubscription(MqttQoS.AT_MOST_ONCE, "sport+")
            .addSubscription(MqttQoS.AT_MOST_ONCE, "$share/g")
            .addSubscription(MqttQoS.AT_MOST_ONCE, "$share/g+/x")
            .addSubscription(MqttQoS.AT_MOST_ONCE, "sport/#")
            // MQTT-3.8.3-4: No Local is not defined for shared subscriptions
            .addSubscription("$share/grp/x", new MqttSubscriptionOption(
                MqttQoS.AT_MOST_ONCE, true, false, MqttSubscriptionOption.RetainedHandlingPolicy.SEND_AT_SUBSCRIBE))
            .build());

        // 0x8F "Topic Filter invalid", 0x00 granted, 0x9E "Shared Subscriptions not supported"
        // reasonCodes() is the raw list; grantedQoSLevels() folds every failure into the generic 0x80.
        assertEquals(List.of(0x8F, 0x8F, 0x8F, 0x8F, 0x00, 0x9E),
            ((MqttSubAckMessage) client.receive(MqttMessageType.SUBACK)).payload().reasonCodes());
    }

    @Test
    void shouldCarryUnsubAckReasonCodesOnMqtt5() {
        Wire v5 = wire();
        connect(v5, "unsub-v5");
        v5.send(MqttMessageBuilders.unsubscribe().messageId(2).addTopicFilter("a/b").build());
        MqttMessage unsubAck = v5.receive(MqttMessageType.UNSUBACK);
        assertEquals(2, ((MqttMessageIdVariableHeader) unsubAck.variableHeader()).messageId());
        assertEquals(List.of((short) 0), ((MqttUnsubAckMessage) unsubAck).payload().unsubscribeReasonCodes());

        // MQTT 3.1.1: the UNSUBACK carries the packet id only.
        Wire v3 = wire(MqttVersion.MQTT_3_1_1);
        v3.send(MqttMessageBuilders.connect().protocolVersion(MqttVersion.MQTT_3_1_1).clientId("unsub-v3").cleanSession(true).build());
        connAckHeader(v3);
        v3.send(MqttMessageBuilders.unsubscribe().messageId(3).addTopicFilter("a/b").build());
        MqttMessage v3Ack = v3.receive(MqttMessageType.UNSUBACK);
        assertEquals(3, ((MqttMessageIdVariableHeader) v3Ack.variableHeader()).messageId());
        assertTrue(((MqttUnsubAckMessage) v3Ack).payload().unsubscribeReasonCodes().isEmpty(),
            "no reason codes on MQTT 3.1.1");
    }

    @Test
    void shouldKeepMqtt5PropertiesAndExpiryThroughInboundQos2() {
        Wire subscriber = wire();
        connect(subscriber, "qos2-subscriber");
        subscriber.send(MqttMessageBuilders.subscribe().messageId(1).addSubscription("qos2/#", MqttSubscriptionOption.onlyFromQos(MqttQoS.AT_LEAST_ONCE)).build());
        subscriber.receive(MqttMessageType.SUBACK);
        Wire publisher = wire();
        connect(publisher, "qos2-publisher");
        MqttProperties properties = new MqttProperties();
        properties.add(new MqttProperties.IntegerProperty(MqttProperties.PAYLOAD_FORMAT_INDICATOR, 1));
        properties.add(new MqttProperties.StringProperty(MqttProperties.CONTENT_TYPE, "application/json"));
        properties.add(new MqttProperties.StringProperty(MqttProperties.RESPONSE_TOPIC, "replies/qos2"));
        properties.add(new MqttProperties.BinaryProperty(MqttProperties.CORRELATION_DATA, new byte[]{7, 7}));
        properties.add(new MqttProperties.UserProperty("trace", "abc"));
        properties.add(new MqttProperties.IntegerProperty(MqttProperties.PUBLICATION_EXPIRY_INTERVAL, 60));

        publisher.send(MqttMessageBuilders.publish().messageId(9).topicName("qos2/data").qos(MqttQoS.EXACTLY_ONCE)
            .retained(false).properties(properties).payload(payload("x")).build());
        assertEquals(9, packetIdOf(publisher.receive(MqttMessageType.PUBREC)));
        publisher.send(pubRel(9));
        assertEquals(9, packetIdOf(publisher.receive(MqttMessageType.PUBCOMP)));

        // The message released by PUBREL is routed with everything it arrived with.
        MqttPublishMessage delivered = (MqttPublishMessage) subscriber.receive(MqttMessageType.PUBLISH);
        assertEquals(MqttQoS.AT_LEAST_ONCE, delivered.fixedHeader().qosLevel());
        MqttProperties seen = delivered.variableHeader().properties();
        assertEquals(1, ((MqttProperties.IntegerProperty) seen.getProperty(MqttProperties.PAYLOAD_FORMAT_INDICATOR)).value());
        assertEquals("application/json", ((MqttProperties.StringProperty) seen.getProperty(MqttProperties.CONTENT_TYPE)).value());
        assertEquals("replies/qos2", ((MqttProperties.StringProperty) seen.getProperty(MqttProperties.RESPONSE_TOPIC)).value());
        assertEquals("abc", ((MqttProperties.UserProperty) seen.getProperties(MqttProperties.USER_PROPERTY).get(0)).value().value);
        int remainingExpiry = ((MqttProperties.IntegerProperty) seen.getProperty(MqttProperties.PUBLICATION_EXPIRY_INTERVAL)).value();
        assertTrue(remainingExpiry > 0 && remainingExpiry <= 60, "expiry " + remainingExpiry);
    }

    @Test
    void shouldTellTheDisplacedConnectionAndPublishItsWillOnTakeover() {
        Wire observer = wire();
        connect(observer, "takeover-observer");
        observer.send(MqttMessageBuilders.subscribe().messageId(1).addSubscription("wills/#", MqttSubscriptionOption.onlyFromQos(MqttQoS.AT_MOST_ONCE)).build());
        observer.receive(MqttMessageType.SUBACK);

        Wire displaced = wire();
        connectWithWill(displaced, "dup", "wills/taken-over");
        Wire fresh = wire();
        connect(fresh, "dup");

        // MQTT-3.1.4-3: the displaced MQTT 5 client learns why its connection ends ...
        MqttMessage disconnect = displaced.receive(MqttMessageType.DISCONNECT);
        assertEquals((byte) 0x8E, ((MqttReasonCodeAndPropertiesVariableHeader) disconnect.variableHeader()).reasonCode());
        displaced.server.runPendingTasks();
        assertFalse(displaced.server.isOpen());
        // ... and its session ends like any non-graceful disconnect: the will (no delay) is published.
        MqttPublishMessage will = (MqttPublishMessage) observer.receive(MqttMessageType.PUBLISH);
        assertEquals("wills/taken-over", will.variableHeader().topicName());
        assertEquals("bye", payloadOf(will));

        // The new connection owns the client id and keeps working.
        fresh.send(publish("wills/from-new", MqttQoS.AT_MOST_ONCE, 1, false, "x"));
        assertEquals("wills/from-new", ((MqttPublishMessage) observer.receive(MqttMessageType.PUBLISH)).variableHeader().topicName());
        // A late report from the old connection has nothing left to clean up.
        displaced.server.runPendingTasks();
        fresh.send(publish("wills/still-alive", MqttQoS.AT_MOST_ONCE, 2, false, "x"));
        assertEquals("wills/still-alive", ((MqttPublishMessage) observer.receive(MqttMessageType.PUBLISH)).variableHeader().topicName());
    }

    @Test
    void shouldRejectAnEmptyTopicNameWithoutATopicAlias() {
        Wire client = wire();
        connect(client, "empty-topic");
        client.send(MqttMessageBuilders.publish().messageId(1).topicName("").qos(MqttQoS.AT_LEAST_ONCE)
            .retained(false).payload(payload("x")).build());
        // MQTT-3.3.2-1: protocol error, reported to an MQTT 5 client before the connection closes.
        MqttMessage reply = client.receive(MqttMessageType.DISCONNECT);
        assertEquals((byte) 0x82, ((MqttReasonCodeAndPropertiesVariableHeader) reply.variableHeader()).reasonCode());
        client.server.runPendingTasks();
        assertFalse(client.server.isOpen());
    }

    @Test
    void shouldEchoOwnPublishUnlessTheSubscriptionIsNoLocal() {
        // MQTT 3.1.1 has no No Local option: a client receives its own publications.
        Wire v3 = wire(MqttVersion.MQTT_3_1_1);
        v3.send(MqttMessageBuilders.connect().protocolVersion(MqttVersion.MQTT_3_1_1).clientId("echo-v3").cleanSession(true).build());
        connAckHeader(v3);
        v3.send(MqttMessageBuilders.subscribe().messageId(1).addSubscription(MqttQoS.AT_MOST_ONCE, "echo/#").build());
        v3.receive(MqttMessageType.SUBACK);
        v3.send(publish("echo/v3", MqttQoS.AT_MOST_ONCE, 1, false, "own"));
        assertEquals("echo/v3", ((MqttPublishMessage) v3.receive(MqttMessageType.PUBLISH)).variableHeader().topicName());

        // MQTT 5 without the option (the default): the same.
        Wire v5 = wire();
        connect(v5, "echo-v5");
        v5.send(MqttMessageBuilders.subscribe().messageId(1).addSubscription("echo/#", MqttSubscriptionOption.onlyFromQos(MqttQoS.AT_MOST_ONCE)).build());
        v5.receive(MqttMessageType.SUBACK);
        v5.send(publish("echo/v5", MqttQoS.AT_MOST_ONCE, 1, false, "own"));
        assertEquals("echo/v5", ((MqttPublishMessage) v5.receive(MqttMessageType.PUBLISH)).variableHeader().topicName());
    }

    @Test
    void shouldResolveTopicAliasesWithinAConnection() {
        Wire publisher = wire();
        connect(publisher, "alias-publisher");
        Wire subscriber = wire();
        connect(subscriber, "alias-subscriber");
        subscriber.send(MqttMessageBuilders.subscribe().messageId(1)
            .addSubscription("sensors/room1/temperature", MqttSubscriptionOption.onlyFromQos(MqttQoS.AT_MOST_ONCE)).build());
        subscriber.receive(MqttMessageType.SUBACK);

        // Register alias 1 for the topic, then publish with an empty topic name and that alias (MQTT-3.3.2-7).
        MqttProperties aliasProps = new MqttProperties();
        aliasProps.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.TOPIC_ALIAS.value(), 1));
        publisher.send(MqttMessageBuilders.publish()
            .messageId(1)
            .topicName("sensors/room1/temperature")
            .qos(MqttQoS.AT_LEAST_ONCE)
            .retained(false)
            .properties(aliasProps)
            .payload(payload("first"))
            .build());
        publisher.receive(MqttMessageType.PUBACK);
        publisher.send(MqttMessageBuilders.publish()
            .messageId(2)
            .topicName("")
            .qos(MqttQoS.AT_LEAST_ONCE)
            .properties(aliasProps)
            .payload(payload("second"))
            .build());
        publisher.receive(MqttMessageType.PUBACK);

        MqttPublishMessage first = (MqttPublishMessage) subscriber.receive(MqttMessageType.PUBLISH);
        MqttPublishMessage second = (MqttPublishMessage) subscriber.receive(MqttMessageType.PUBLISH);
        assertEquals("sensors/room1/temperature", first.variableHeader().topicName());
        assertEquals("first", payloadOf(first));
        assertEquals("sensors/room1/temperature", second.variableHeader().topicName());
        assertEquals("second", payloadOf(second));
    }

    @Test
    void shouldPublishTheWillOnlyForADisconnectWithWillMessage() {
        Wire observer = wire();
        connect(observer, "will-observer");
        observer.send(MqttMessageBuilders.subscribe().messageId(1)
            .addSubscription("wills/#", MqttSubscriptionOption.onlyFromQos(MqttQoS.AT_MOST_ONCE)).build());
        observer.receive(MqttMessageType.SUBACK);

        // Reason code 0x00: no will.
        Wire graceful = wire();
        connectWithWill(graceful, "graceful", "wills/graceful");
        graceful.send(MqttMessageBuilders.disconnect().reasonCode((byte) 0x00).build());
        graceful.server.runPendingTasks();
        observer.server.runPendingTasks();
        assertNull(observer.receiveAny());

        // Reason code 0x04 "Disconnect with Will Message": the will is published.
        Wire withWill = wire();
        connectWithWill(withWill, "with-will", "wills/with-will");
        withWill.send(MqttMessageBuilders.disconnect().reasonCode((byte) 0x04).build());
        MqttPublishMessage will = (MqttPublishMessage) observer.receive(MqttMessageType.PUBLISH);
        assertEquals("wills/with-will", will.variableHeader().topicName());
        assertEquals("bye", payloadOf(will));
    }

    @Test
    void shouldCompleteTheQos2ExchangeAndReportUnknownPacketIds() {
        Wire client = wire();
        connect(client, "qos2-client");
        client.send(publish("qos2/topic", MqttQoS.EXACTLY_ONCE, 7, false, "once"));
        MqttMessage pubRec = client.receive(MqttMessageType.PUBREC);
        assertEquals(7, packetIdOf(pubRec));
        assertEquals(0, reasonCodeOf(pubRec));
        client.send(pubRel(7));
        MqttMessage pubComp = client.receive(MqttMessageType.PUBCOMP);
        assertEquals(7, packetIdOf(pubComp));

        // MQTT-4.3.3-6: PUBREL for an id that was never used gets reason 0x92 "Packet Identifier not found".
        client.send(pubRel(4242));
        MqttMessage notFound = client.receive(MqttMessageType.PUBCOMP);
        assertEquals(4242, packetIdOf(notFound));
        assertEquals((byte) 0x92, reasonCodeOf(notFound));

        // MQTT 3.1.1 has no reason codes: the reply is a bare PUBCOMP with the packet id.
        Wire v3 = wire(MqttVersion.MQTT_3_1_1);
        v3.send(MqttMessageBuilders.connect().protocolVersion(MqttVersion.MQTT_3_1_1).clientId("qos2-v3").cleanSession(true).build());
        assertNotNull(v3.receive(MqttMessageType.CONNACK));
        v3.send(pubRel(4242));
        MqttMessage v3Comp = v3.receive(MqttMessageType.PUBCOMP);
        assertEquals(4242, packetIdOf(v3Comp));
        assertEquals(0, reasonCodeOf(v3Comp));
    }

    @Test
    void shouldAckQos1PublishesAndReportTheMaximumPacketSize() {
        Wire client = wire();
        MqttConnAckVariableHeader connAck = connect(client, "qos1-client");
        client.send(publish("qos1/topic", MqttQoS.AT_LEAST_ONCE, 5, false, "x"));
        MqttMessage pubAck = client.receive(MqttMessageType.PUBACK);
        assertEquals(5, packetIdOf(pubAck));
        assertEquals(0, reasonCodeOf(pubAck));

        // MQTT-3.2.2.3.5: Maximum Packet Size is not advertised, so any size up to the transport limit is accepted.
        assertNull(connAck.properties().getProperty(MqttProperties.MqttPropertyType.MAXIMUM_PACKET_SIZE.value()));
    }

    private static MqttMessage pubRel(int packetId) {
        return new MqttMessage(
            new MqttFixedHeader(MqttMessageType.PUBREL, false, MqttQoS.AT_LEAST_ONCE, false, 0),
            MqttMessageIdVariableHeader.from(packetId)
        );
    }

    /** PUBACK/PUBREC/PUBCOMP carry a packet id; a reason code is only present when it is not 0x00. */
    private static int packetIdOf(MqttMessage pubReply) {
        return ((MqttMessageIdVariableHeader) pubReply.variableHeader()).messageId();
    }

    private static byte reasonCodeOf(MqttMessage pubReply) {
        if (pubReply.variableHeader() instanceof MqttPubReplyMessageVariableHeader header) {
            return header.reasonCode();
        }
        return 0;
    }

    private static MqttMessage connectPacket(String clientId) {
        return MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_5)
            .clientId(clientId)
            .cleanSession(true)
            .keepAlive(30)
            .build();
    }

    private static MqttMessage publish(String topic, MqttQoS qos, int packetId, boolean retain, String body) {
        MqttMessageBuilders.PublishBuilder builder = MqttMessageBuilders.publish()
            .messageId(packetId)
            .topicName(topic)
            .qos(qos)
            .retained(retain)
            .payload(payload(body));
        return builder.build();
    }

    private static ByteBuf payload(String body) {
        return Unpooled.copiedBuffer(body, StandardCharsets.UTF_8);
    }

    private static String payloadOf(MqttPublishMessage message) {
        return message.payload().toString(StandardCharsets.UTF_8);
    }

    private MqttConnAckVariableHeader connect(Wire client, String clientId) {
        client.send(connectPacket(clientId));
        return connAckHeader(client);
    }

    /** The CONNACK as decoded from the wire (Netty hands out a generic {@link MqttMessage}). */
    private static MqttConnAckVariableHeader connAckHeader(Wire client) {
        MqttMessage connAck = client.receive(MqttMessageType.CONNACK);
        MqttConnAckVariableHeader header = (MqttConnAckVariableHeader) connAck.variableHeader();
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, header.connectReturnCode());
        return header;
    }

    private void connectWithWill(Wire client, String clientId, String willTopic) {
        client.send(MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_5)
            .clientId(clientId)
            .cleanSession(true)
            .willFlag(true)
            .willTopic(willTopic)
            .willMessage("bye".getBytes(StandardCharsets.UTF_8))
            .willQoS(MqttQoS.AT_MOST_ONCE)
            .willRetain(false)
            .build());
        connAckHeader(client);
    }

    private Wire wire() {
        return wire(MqttVersion.MQTT_5);
    }

    private Wire wire(MqttVersion version) {
        Wire wire = new Wire(handler, version);
        wires.add(wire);
        return wire;
    }

    /** A client-side view of one connection: packets in, encoded by the codec, decoded on the way out. */
    private static final class Wire {
        private final EmbeddedChannel server;
        private final EmbeddedChannel clientEncoder = new EmbeddedChannel(MqttEncoder.INSTANCE);
        private final EmbeddedChannel clientDecoder;

        Wire(MqttBrokerMessageHandler handler, MqttVersion version) {
            // Netty's decoder learns the protocol version from a CONNECT it has seen; a client-side
            // decoder starts with a CONNACK, so the version is set on its channel directly.
            clientDecoder = new EmbeddedChannel(new MqttDecoder(MAX_PACKET_BYTES));
            clientDecoder.attr(AttributeKey.<MqttVersion>valueOf("NETTY_CODEC_MQTT_VERSION")).set(version);
            server = new EmbeddedChannel(
                new MqttDecoder(MAX_PACKET_BYTES),
                MqttEncoder.INSTANCE,
                new SimpleChannelInboundHandler<MqttMessage>() {
                    @Override
                    protected void channelRead0(ChannelHandlerContext ctx, MqttMessage msg) {
                        handler.onMessage(ctx, msg);
                    }

                    @Override
                    public void channelInactive(ChannelHandlerContext ctx) {
                        handler.onDisconnect(ctx.channel());
                    }
                }
            );
        }

        void send(MqttMessage packet) {
            clientEncoder.writeOutbound(packet);
            ByteBuf encoded = clientEncoder.readOutbound();
            server.writeInbound(encoded);
        }

        /** Waits (without blocking) for the next packet of the given type; fails if another type comes first. */
        MqttMessage receive(MqttMessageType type) {
            MqttMessage message = receiveAny();
            assertNotNull(message, "expected " + type + " but nothing was sent");
            assertEquals(type, message.fixedHeader().messageType(), "unexpected packet: " + message);
            return message;
        }

        MqttMessage receiveAny() {
            ByteBuf encoded = server.readOutbound();
            if (encoded == null) {
                // Retained replays are scheduled on the event loop and written without an explicit flush.
                server.runPendingTasks();
                server.flush();
                encoded = server.readOutbound();
            }
            if (encoded == null) {
                return null;
            }
            clientDecoder.writeInbound(encoded);
            return clientDecoder.readInbound();
        }

        void close() {
            server.close();
            clientEncoder.finishAndReleaseAll();
            clientDecoder.finishAndReleaseAll();
        }
    }

    private static MqttBrokerMessageHandler newHandler() {
        ClientAuthenticator authenticator = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow(false);
            }
        };
        List<RetainedMessage> retained = new ArrayList<>();
        RetainedMessageStore retainedStore = new RetainedMessageStore() {
            @Override
            public void saveOrRemove(RetainedMessage message) {
                retained.removeIf(existing -> existing.topic().equals(message.topic()));
                if (message.payload() != null && message.payload().length > 0) {
                    retained.add(message);
                }
            }

            @Override
            public List<RetainedMessage> findByTopicFilter(String topicFilter) {
                return Collections.unmodifiableList(retained);
            }
        };
        return new MqttBrokerMessageHandler(
            new LocalSessionRegistry(),
            new LocalSubscriptionRegistry(),
            retainedStore,
            authenticator,
            ClientBlacklist.NOOP,
            new AllowAllAclAuthorizer(),
            new SharedSubscriptionManager(),
            MessageBridge.NOOP,
            false,
            true,
            Qos1InflightStore.NOOP,
            Qos2InflightStore.NOOP,
            WillMessageStore.NOOP,
            MAX_PACKET_BYTES,
            new DefaultGlobalSubscriptionRegistry(),
            "node-1",
            command -> 1L,
            (topic, payload, publishQos, targetPlans) -> {
            },
            AdminReporter.NOOP,
            "default",
            "",
            2,
            false,
            1000,
            BrokerRateLimitConfig.of(false, 0, false, 0, "fixed_window", false, 0, 0, "fixed_window", 60, 300)
        );
    }
}
