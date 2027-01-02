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

import com.jmqx.acl.AclAction;
import com.jmqx.acl.AclAuthorizer;
import com.jmqx.acl.AclDecision;
import com.jmqx.acl.AclRequest;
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
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttSubAckMessage;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CONNECT-time authorization and MQTT 5 session expiry handling in {@link MqttBrokerMessageHandler}.
 */
class MqttBrokerMessageHandlerConnectSecurityTest {

    @Test
    void shouldTreatSessionExpiryFFFFFFFFAsNeverExpire() {
        MqttBrokerMessageHandler handler = newHandler(new AllowAllAclAuthorizer());

        // Session Expiry Interval 0xFFFFFFFF decodes to -1 and means "never expires".
        EmbeddedChannel first = newChannel(handler);
        handler.onMessage(first.pipeline().firstContext(), connectNeverExpiring("exp-1"));
        MqttConnAckMessage firstAck = (MqttConnAckMessage) first.readOutbound();
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, firstAck.variableHeader().connectReturnCode());
        assertFalse(firstAck.variableHeader().isSessionPresent());

        handler.onMessage(first.pipeline().firstContext(), MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription(MqttQoS.AT_MOST_ONCE, "env/temp")
            .build());
        assertEquals(MqttMessageType.SUBACK, ((MqttMessage) first.readOutbound()).fixedHeader().messageType());
        handler.onDisconnect(first);

        // The session (and its subscription) must survive the disconnect and be presented on reconnect.
        EmbeddedChannel second = newChannel(handler);
        handler.onMessage(second.pipeline().firstContext(), connectNeverExpiring("exp-1"));
        MqttConnAckMessage secondAck = (MqttConnAckMessage) second.readOutbound();
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED, secondAck.variableHeader().connectReturnCode());
        assertTrue(secondAck.variableHeader().isSessionPresent(), "session with expiry 0xFFFFFFFF must not be dropped");
    }

    @Test
    void shouldExpireMqtt311PersistentSessionsAfterTheConfiguredInterval() throws Exception {
        MqttBrokerMessageHandler handler = newHandler(new AllowAllAclAuthorizer());
        // MQTT 3.1.1 has no Session Expiry Interval: a cleanSession=false session lives as long as the
        // broker setting says instead of forever.
        handler.setPersistentSessionExpirySeconds(1);

        EmbeddedChannel first = newChannel(handler);
        handler.onMessage(first.pipeline().firstContext(), connectMqtt311Persistent("exp-v311"));
        assertFalse(((MqttConnAckMessage) first.readOutbound()).variableHeader().isSessionPresent());
        handler.onMessage(first.pipeline().firstContext(), MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription(MqttQoS.AT_LEAST_ONCE, "env/temp")
            .build());
        assertEquals(MqttMessageType.SUBACK, ((MqttMessage) first.readOutbound()).fixedHeader().messageType());
        handler.onDisconnect(first);

        // Still inside the interval: the session is presented again.
        EmbeddedChannel second = newChannel(handler);
        handler.onMessage(second.pipeline().firstContext(), connectMqtt311Persistent("exp-v311"));
        assertTrue(((MqttConnAckMessage) second.readOutbound()).variableHeader().isSessionPresent());
        handler.onDisconnect(second);

        Thread.sleep(1500L);

        EmbeddedChannel third = newChannel(handler);
        handler.onMessage(third.pipeline().firstContext(), connectMqtt311Persistent("exp-v311"));
        assertFalse(((MqttConnAckMessage) third.readOutbound()).variableHeader().isSessionPresent(),
            "the v3.1.1 persistent session must be gone once the configured expiry elapsed");
        handler.onDisconnect(third);
    }

    private static MqttConnectMessage connectMqtt311Persistent(String clientId) {
        return MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_3_1_1)
            .clientId(clientId)
            .cleanSession(false)
            .build();
    }

    @Test
    void shouldRefuseWillTopicDeniedByPublishAcl() {
        AtomicReference<AclRequest> seenRequest = new AtomicReference<>();
        AclAuthorizer denyForbidden = new AclAuthorizer() {
            @Override
            public AclDecision authorize(AclRequest request) {
                return decide(request);
            }

            @Override
            public AclDecision tryAuthorizeFast(AclRequest request) {
                return decide(request);
            }

            private AclDecision decide(AclRequest request) {
                seenRequest.set(request);
                return request.getTopic().startsWith("forbidden/") ? AclDecision.DENY : AclDecision.ALLOW;
            }
        };
        MqttBrokerMessageHandler handler = newHandler(denyForbidden);

        // v5: CONNACK 0x87 "Not authorized" for a will the client may not publish.
        EmbeddedChannel denied = newChannel(handler);
        handler.onMessage(denied.pipeline().firstContext(), connectWithWill(MqttVersion.MQTT_5, "will-denied", "forbidden/x"));
        MqttConnAckMessage deniedAck = (MqttConnAckMessage) denied.readOutbound();
        assertEquals(MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED_5, deniedAck.variableHeader().connectReturnCode());
        assertEquals(AclAction.PUBLISH, seenRequest.get().getAction());
        assertEquals("forbidden/x", seenRequest.get().getTopic());
        assertEquals("will-denied", seenRequest.get().getClientId());
        denied.runPendingTasks();
        assertFalse(denied.isOpen(), "a refused CONNECT must close the connection");

        // v3.1.1: return code 5 "not authorized".
        EmbeddedChannel deniedV3 = newChannel(handler);
        handler.onMessage(deniedV3.pipeline().firstContext(), connectWithWill(MqttVersion.MQTT_3_1_1, "will-denied-v3", "forbidden/y"));
        assertEquals(MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED,
            ((MqttConnAckMessage) deniedV3.readOutbound()).variableHeader().connectReturnCode());

        // A will on an allowed topic still connects.
        EmbeddedChannel allowed = newChannel(handler);
        handler.onMessage(allowed.pipeline().firstContext(), connectWithWill(MqttVersion.MQTT_5, "will-allowed", "allowed/x"));
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED,
            ((MqttConnAckMessage) allowed.readOutbound()).variableHeader().connectReturnCode());
    }

    @Test
    void shouldRefuseWillOnSystemTopicEvenForSuperuser() {
        MqttBrokerMessageHandler handler = newHandler(new AllowAllAclAuthorizer(), true);
        EmbeddedChannel channel = newChannel(handler);
        handler.onMessage(channel.pipeline().firstContext(), connectWithWill(MqttVersion.MQTT_5, "will-sys", "$SYS/dashboard/default/cluster/overview"));
        assertEquals(MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED_5,
            ((MqttConnAckMessage) channel.readOutbound()).variableHeader().connectReturnCode());
    }

    @Test
    void shouldDenyClientPublishToSystemTopicsEvenWithAllowAllAcl() {
        MqttBrokerMessageHandler handler = newHandler(new AllowAllAclAuthorizer(), true);

        EmbeddedChannel subscriber = newChannel(handler);
        handler.onMessage(subscriber.pipeline().firstContext(), connectPacket("wildcard-sub"));
        assertNotNull(subscriber.readOutbound());
        handler.onMessage(subscriber.pipeline().firstContext(), MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription(MqttQoS.AT_MOST_ONCE, "#")
            .build());
        assertEquals(MqttMessageType.SUBACK, ((MqttMessage) subscriber.readOutbound()).fixedHeader().messageType());

        EmbeddedChannel publisher = newChannel(handler);
        handler.onMessage(publisher.pipeline().firstContext(), connectPacket("forgery-pub"));
        assertNotNull(publisher.readOutbound());
        for (String topic : List.of("$SYS/dashboard/default/cluster/overview", "$share/group/env/temp", "env/temp")) {
            handler.onMessage(publisher.pipeline().firstContext(), MqttMessageBuilders.publish()
                .topicName(topic)
                .qos(MqttQoS.AT_MOST_ONCE)
                .payload(Unpooled.copiedBuffer("{}", StandardCharsets.UTF_8))
                .build());
        }

        // The forged server-owned topics never reach subscribers; only the ordinary topic does. Broker
        // lifecycle events on $SYS/... are not matched by a leading '#' either (MQTT-4.7.2-1).
        List<String> deliveredTopics = new java.util.ArrayList<>();
        Object outbound;
        while ((outbound = subscriber.readOutbound()) != null) {
            assertTrue(outbound instanceof MqttPublishMessage, "unexpected outbound: " + outbound);
            deliveredTopics.add(((MqttPublishMessage) outbound).variableHeader().topicName());
        }
        assertEquals(List.of("env/temp"), deliveredTopics);
    }

    @Test
    void shouldLimitDashboardSessionToTheDashboardFeed() {
        MqttBrokerMessageHandler handler = newHandler(new AllowAllAclAuthorizer(), true);

        // An ordinary superuser (client id outside the reserved prefix) keeps full access: it receives
        // everything published to factory/#.
        EmbeddedChannel superuser = newChannel(handler);
        handler.onMessage(superuser.pipeline().firstContext(), connectPacket("ops-tool-1"));
        assertNotNull(superuser.readOutbound());
        handler.onMessage(superuser.pipeline().firstContext(), MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription(MqttQoS.AT_MOST_ONCE, "factory/#")
            .build());
        assertEquals(List.of(0), ((MqttSubAckMessage) superuser.readOutbound()).payload().grantedQoSLevels());

        // The console's live-data connection (client id "admin-<random>", superuser) may only subscribe
        // below $SYS/dashboard/ ...
        EmbeddedChannel dashboard = newChannel(handler);
        handler.onMessage(dashboard.pipeline().firstContext(), connectPacket("admin-7f3a9c"));
        assertEquals(MqttConnectReturnCode.CONNECTION_ACCEPTED,
            ((MqttConnAckMessage) dashboard.readOutbound()).variableHeader().connectReturnCode());
        handler.onMessage(dashboard.pipeline().firstContext(), MqttMessageBuilders.subscribe()
            .messageId(1)
            .addSubscription(MqttQoS.AT_MOST_ONCE, "$SYS/dashboard/default/#")
            .addSubscription(MqttQoS.AT_MOST_ONCE, "factory/secret/#")
            .build());
        assertEquals(List.of(0, MqttQoS.FAILURE.value()),
            ((MqttSubAckMessage) dashboard.readOutbound()).payload().grantedQoSLevels());

        // ... and never publishes, not even to ordinary topics.
        handler.onMessage(dashboard.pipeline().firstContext(), MqttMessageBuilders.publish()
            .topicName("factory/line1")
            .qos(MqttQoS.AT_MOST_ONCE)
            .payload(Unpooled.copiedBuffer("x", StandardCharsets.UTF_8))
            .build());
        assertNull(superuser.readOutbound(), "a dashboard session must not be able to publish");
    }

    private static MqttConnectMessage connectNeverExpiring(String clientId) {
        MqttProperties properties = new MqttProperties();
        properties.add(new MqttProperties.IntegerProperty(MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value(), -1));
        return MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_5)
            .clientId(clientId)
            .cleanSession(false)
            .properties(properties)
            .build();
    }

    private static MqttConnectMessage connectWithWill(MqttVersion version, String clientId, String willTopic) {
        return MqttMessageBuilders.connect()
            .protocolVersion(version)
            .clientId(clientId)
            .cleanSession(true)
            .willFlag(true)
            .willTopic(willTopic)
            .willMessage("bye".getBytes(StandardCharsets.UTF_8))
            .willQoS(MqttQoS.AT_MOST_ONCE)
            .willRetain(false)
            .build();
    }

    private static MqttConnectMessage connectPacket(String clientId) {
        return MqttMessageBuilders.connect()
            .protocolVersion(MqttVersion.MQTT_5)
            .clientId(clientId)
            .cleanSession(true)
            .keepAlive(60)
            .build();
    }

    private static EmbeddedChannel newChannel(MqttBrokerMessageHandler handler) {
        return new EmbeddedChannel(new SimpleChannelInboundHandler<MqttMessage>() {
            @Override
            protected void channelRead0(ChannelHandlerContext ctx, MqttMessage msg) {
                handler.onMessage(ctx, msg);
            }

            @Override
            public void channelInactive(ChannelHandlerContext ctx) throws Exception {
                handler.onDisconnect(ctx.channel());
                super.channelInactive(ctx);
            }
        });
    }

    private static MqttBrokerMessageHandler newHandler(AclAuthorizer aclAuthorizer) {
        return newHandler(aclAuthorizer, false);
    }

    private static MqttBrokerMessageHandler newHandler(AclAuthorizer aclAuthorizer, boolean superuser) {
        ClientAuthenticator authenticator = new ClientAuthenticator() {
            @Override
            public AuthResult authenticateResult(String clientId, String username, String password) {
                return AuthResult.allow(superuser);
            }

            @Override
            public AuthResult tryAuthenticateFast(String clientId, String username, String password) {
                return AuthResult.allow(superuser);
            }
        };
        return new MqttBrokerMessageHandler(
            new LocalSessionRegistry(),
            new LocalSubscriptionRegistry(),
            NOOP_RETAINED_STORE,
            authenticator,
            ClientBlacklist.NOOP,
            aclAuthorizer,
            new SharedSubscriptionManager(),
            MessageBridge.NOOP,
            false,
            true,
            Qos1InflightStore.NOOP,
            Qos2InflightStore.NOOP,
            WillMessageStore.NOOP,
            1024 * 1024,
            new DefaultGlobalSubscriptionRegistry(),
            "node-1",
            command -> 1L,
            (topic, payload, publishQos, targetPlans) -> {
            },
            AdminReporter.NOOP,
            "default",
            "",
            2,
            true,
            1000,
            BrokerRateLimitConfig.of(false, 0, false, 0, "fixed_window", false, 0, 0, "fixed_window", 60, 300)
        );
    }

    private static final RetainedMessageStore NOOP_RETAINED_STORE = new RetainedMessageStore() {
        @Override
        public void saveOrRemove(RetainedMessage message) {
        }

        @Override
        public List<RetainedMessage> findByTopicFilter(String topicFilter) {
            return Collections.emptyList();
        }
    };
}
