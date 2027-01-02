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
import com.jmqx.bridge.BridgeMessage;
import com.jmqx.bridge.MessageBridge;
import com.jmqx.broker.protocol.MqttPacketFactory;
import com.jmqx.broker.protocol.TopicAliasTable;
import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.broker.qos.InboundQos2Publish;
import com.jmqx.broker.ratelimit.BrokerRateLimiter;
import com.jmqx.broker.retained.RetainedCommandReplicator;
import com.jmqx.common.TopicMatcher;
import com.jmqx.rule.RuleEngine;
import com.jmqx.rule.RuleMessage;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.spi.BrokerHookRegistry;
import com.jmqx.spi.MessagePublishedEvent;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.trace.LogTraceManager;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Handles MQTT PUBLISH, QoS 1/2 acknowledgement flows (PUBACK/PUBREC/PUBREL/PUBCOMP),
 * ACL authorization sequencing, retained writes, rule engine dispatch, and bridges.
 */
final class PublishAndQosProcessor {
    private final SessionRegistry sessionRegistry;
    private final RetainedMessageStore retainedMessageStore;
    private final RetainedCommandReplicator retainedCommandReplicator;
    private final PublishRouter publishRouter;
    private final BrokerInflightManager inflightManager;
    private final AclAuthorizer aclAuthorizer;
    private final MessageBridge messageBridge;
    private final BrokerRateLimiter rateLimiter;
    private final VirtualThreadBulkheadExecutor publishAclExecutor;
    private final SecurityPipelineMetrics securityPipelineMetrics;
    private final BrokerSessionCoordinator sessionCoordinator;
    private final AtomicBoolean closed;
    private final BrokerHookRegistry hookRegistry;
    private final boolean retainedEnabled;
    private final int maxAllowedQos;
    private final Logger log;

    private volatile boolean bridgeEnabled;
    private volatile List<String> bridgeTopicFilters;
    private volatile RuleEngine ruleEngine;

    PublishAndQosProcessor(
        SessionRegistry sessionRegistry,
        RetainedMessageStore retainedMessageStore,
        RetainedCommandReplicator retainedCommandReplicator,
        PublishRouter publishRouter,
        BrokerInflightManager inflightManager,
        AclAuthorizer aclAuthorizer,
        MessageBridge messageBridge,
        boolean bridgeEnabled,
        String bridgeTopicFilters,
        boolean retainedEnabled,
        int maxAllowedQos,
        BrokerRateLimiter rateLimiter,
        VirtualThreadBulkheadExecutor publishAclExecutor,
        SecurityPipelineMetrics securityPipelineMetrics,
        BrokerSessionCoordinator sessionCoordinator,
        AtomicBoolean closed,
        BrokerHookRegistry hookRegistry,
        Logger log
    ) {
        this.sessionRegistry = sessionRegistry;
        this.retainedMessageStore = retainedMessageStore;
        this.retainedCommandReplicator = retainedCommandReplicator;
        this.publishRouter = publishRouter;
        this.inflightManager = inflightManager;
        this.aclAuthorizer = aclAuthorizer;
        this.messageBridge = messageBridge;
        this.bridgeEnabled = bridgeEnabled;
        this.bridgeTopicFilters = MqttProtocolSupport.parseBridgeTopicFilters(bridgeTopicFilters);
        this.retainedEnabled = retainedEnabled;
        this.maxAllowedQos = maxAllowedQos;
        this.rateLimiter = rateLimiter;
        this.publishAclExecutor = publishAclExecutor;
        this.securityPipelineMetrics = securityPipelineMetrics;
        this.sessionCoordinator = sessionCoordinator;
        this.closed = closed;
        this.hookRegistry = hookRegistry == null ? BrokerHookRegistry.empty() : hookRegistry;
        this.log = log;
    }

    void updateBridgeSettings(boolean enabled, String rawTopicFilters) {
        this.bridgeEnabled = enabled;
        this.bridgeTopicFilters = MqttProtocolSupport.parseBridgeTopicFilters(rawTopicFilters);
    }

    void setRuleEngine(RuleEngine ruleEngine) {
        this.ruleEngine = ruleEngine;
    }

    boolean shouldBridgeTopic(String topic) {
        if (!bridgeEnabled || topic == null || topic.isBlank()) {
            return false;
        }
        if (bridgeTopicFilters.isEmpty()) {
            return !topic.startsWith(MqttProtocolSupport.DASHBOARD_TOPIC_PREFIX);
        }
        for (String filter : bridgeTopicFilters) {
            if (TopicMatcher.matches(filter, topic)) {
                return true;
            }
        }
        return false;
    }

    void publishRuleRepublish(String topic, byte[] payload, int qos, boolean retain) {
        if (closed.get() || topic == null || topic.isBlank() || payload == null) {
            return;
        }
        RoutablePayload routablePayload = RoutablePayload.fromBytes(payload);
        try {
            processApplicationPublish("$rule", topic, routablePayload, qos, retain, 0L, MqttProperties.NO_PROPERTIES, false);
        } finally {
            routablePayload.release();
        }
    }

    void publishSystemTopic(String topic, byte[] payload) {
        if (closed.get() || topic == null || topic.isBlank() || payload == null) {
            return;
        }
        publishInternal("system", topic, payload, MqttQoS.AT_MOST_ONCE.value(), false);
    }

    void onClusterPublish(String topic, byte[] payload, int publishQos, boolean includeNormal, Set<String> sharedGroups) {
        if (closed.get()) {
            return;
        }
        publishRouter.onClusterPublish(topic, payload, publishQos, includeNormal, sharedGroups);
    }

    void publishInternal(String sourceClientId, String topic, byte[] payload, int qos, boolean retain) {
        publishInternal(sourceClientId, topic, payload, qos, retain, 0L, MqttProperties.NO_PROPERTIES);
    }

    void publishInternal(
        String sourceClientId,
        String topic,
        byte[] payload,
        int qos,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        RoutablePayload routablePayload = RoutablePayload.fromBytes(payload);
        try {
            processApplicationPublish(sourceClientId, topic, routablePayload, qos, retain, expireAtMs, mqtt5Properties);
        } finally {
            routablePayload.release();
        }
    }

    void handlePublish(ChannelHandlerContext ctx, MqttPublishMessage message) {
        PreparedPublish preparedPublish = preparePublish(ctx, message);
        if (preparedPublish == null) {
            return;
        }
        PublishContext publishContext = preparedPublish.context();
        MqttProtocolSupport.ChannelTaskSequencer sequencer = ctx.channel().hasAttr(MqttProtocolSupport.PUBLISH_TASK_SEQUENCER)
            ? ctx.channel().attr(MqttProtocolSupport.PUBLISH_TASK_SEQUENCER).get()
            : null;
        if (sequencer == null || sequencer.isIdle()) {
            AclDecision fastDecision;
            try {
                fastDecision = tryAuthorizePublishFast(preparedPublish.session(), publishContext);
            } catch (Throwable throwable) {
                completePublishAfterAcl(ctx, publishContext, null, throwable);
                return;
            }
            if (fastDecision != null) {
                completePublishAfterAcl(ctx, publishContext, fastDecision, null);
                return;
            }
        }
        MqttProtocolSupport.publishSequencer(ctx.channel()).submit(() -> {
            AclDecision fastDecision;
            try {
                fastDecision = tryAuthorizePublishFast(preparedPublish.session(), publishContext);
            } catch (Throwable throwable) {
                return MqttProtocolSupport.executeOnEventLoopIfNeeded(
                    ctx,
                    () -> completePublishAfterAcl(ctx, publishContext, null, throwable)
                ).whenComplete((ignored, err) -> publishContext.payload().release());
            }
            if (fastDecision != null) {
                return MqttProtocolSupport.executeOnEventLoopIfNeeded(
                    ctx,
                    () -> completePublishAfterAcl(ctx, publishContext, fastDecision, null)
                ).whenComplete((ignored, err) -> publishContext.payload().release());
            }
            return authorizePublishAsync(preparedPublish.session(), publishContext)
                .handle(PublishAclEvaluation::new)
                .thenCompose(result -> MqttProtocolSupport.executeOnEventLoop(
                    ctx,
                    () -> completePublishAfterAcl(ctx, publishContext, result.decision(), result.error())
                ))
                .whenComplete((ignored, err) -> publishContext.payload().release());
        });
    }

    void handlePubAck(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        inflightManager.onPubAck(clientId, packetId);
    }

    /** QoS 2 phase 2: reply with PUBREL after PUBREC and wait for PUBCOMP before clearing state. */
    void handlePubRec(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        if (inflightManager.onPubRec(clientId, packetId)) {
            ctx.writeAndFlush(MqttPacketFactory.buildPubRelMessage(packetId));
        }
    }

    /** QoS 2 phase 3: process application publish after PUBREL and reply with PUBCOMP. */
    void handlePubRel(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        BrokerInflightManager.InboundQos2ReleaseDecision decision = inflightManager.onPubRel(clientId, packetId);
        if (decision.shouldProcess()) {
            InboundQos2Publish publish = decision.publish();
            RoutablePayload routablePayload = RoutablePayload.fromBytes(publish.payload());
            try {
                processApplicationPublish(
                    clientId,
                    publish.topic(),
                    routablePayload,
                    capByMaxQos(MqttQoS.EXACTLY_ONCE.value()),
                    publish.retain(),
                    publish.expireAtMs(),
                    publish.mqtt5Properties()
                );
            } finally {
                routablePayload.release();
            }
            inflightManager.markInboundQos2Completed(clientId, packetId);
        }
        boolean mqtt5 = sessionCoordinator.isMqtt5Session(clientId);
        if (decision.isMissing() && mqtt5) {
            // MQTT-4.3.3-6: answer unknown packet id with reason 0x92 instead of 0x00.
            ctx.writeAndFlush(MqttPacketFactory.buildMqtt5PubComp(packetId, MqttProtocolSupport.PACKET_IDENTIFIER_NOT_FOUND));
            return;
        }
        ChannelFuture future = ctx.writeAndFlush(MqttPacketFactory.buildPubCompMessage(packetId));
        if (decision.shouldCleanupAfterAck()) {
            future.addListener(writeFuture -> {
                if (writeFuture.isSuccess()) {
                    inflightManager.removeInboundQos2(clientId, packetId);
                }
            });
        }
    }

    /** QoS 2 phase 4: clear outbound inflight state after PUBCOMP. */
    void handlePubComp(ChannelHandlerContext ctx, MqttMessage message) {
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        Integer packetId = MqttPacketFactory.extractPacketId(message);
        if (clientId == null || packetId == null) {
            return;
        }
        inflightManager.onPubComp(clientId, packetId);
    }

    private void processApplicationPublish(
        String clientId,
        String topic,
        RoutablePayload payload,
        int qos,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties
    ) {
        processApplicationPublish(clientId, topic, payload, qos, retain, expireAtMs, mqtt5Properties, true);
    }

    private void processApplicationPublish(
        String clientId,
        String topic,
        RoutablePayload payload,
        int qos,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties,
        boolean evaluateRules
    ) {
        RuleEngine engine = evaluateRules ? this.ruleEngine : null;
        boolean ruleActive = engine != null && engine.hasEnabledRules();
        boolean hooksActive = !hookRegistry.isEmpty();
        boolean needBytes = (retain && retainedEnabled) || shouldBridgeTopic(topic) || ruleActive || hooksActive;
        byte[] materialized = needBytes ? payload.toBytes() : null;
        if (retain && retainedEnabled) {
            if (expireAtMs > 0L && materialized != null) {
                retainedMessageStore.saveOrRemove(new RetainedMessage(topic, materialized, qos, true, expireAtMs));
            }
            retainedCommandReplicator.submitRetainedWithClusterSync(topic, materialized, qos, expireAtMs);
        }
        publishRouter.routeMessage(clientId, topic, payload, qos, retain, expireAtMs, mqtt5Properties);
        if (hooksActive) {
            hookRegistry.fireMessagePublished(new MessagePublishedEvent(
                clientId,
                resolveUsername(clientId),
                topic,
                materialized != null ? materialized : payload.toBytes(),
                qos,
                retain,
                System.currentTimeMillis()
            ));
        }
        if (ruleActive) {
            engine.onPublish(new RuleMessage(
                clientId,
                resolveUsername(clientId),
                topic,
                materialized,
                qos,
                retain,
                System.currentTimeMillis(),
                MqttProtocolSupport.extractUserPropertyMap(mqtt5Properties)
            ));
        }
        if (shouldBridgeTopic(topic)) {
            messageBridge.publish(new BridgeMessage(
                clientId,
                topic,
                materialized != null ? materialized : payload.toBytes(),
                qos,
                retain,
                System.currentTimeMillis()
            ));
        }
    }

    private String resolveUsername(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return null;
        }
        ClientSession session = sessionRegistry.get(clientId).orElse(null);
        return session == null ? null : session.username();
    }

    private PreparedPublish preparePublish(ChannelHandlerContext ctx, MqttPublishMessage message) {
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        if (clientId == null) {
            ctx.close();
            return null;
        }
        String topic = message.variableHeader().topicName();
        MqttProperties publishProps = message.variableHeader().properties();
        TopicAliasTable aliasTable = ctx.channel().attr(MqttProtocolSupport.TOPIC_ALIAS_TABLE).get();
        if (aliasTable != null) {
            int alias = MqttProtocolSupport.readIntProperty(publishProps, MqttProperties.MqttPropertyType.TOPIC_ALIAS, 0);
            try {
                topic = aliasTable.bindOrResolve(alias, topic);
            } catch (TopicAliasTable.TopicAliasException aliasEx) {
                log.fine(() -> "[PUBLISH][ALIAS] clientId=" + clientId + ", error=" + aliasEx.getMessage());
                ctx.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(aliasEx.reasonCode()))
                    .addListener(future -> ctx.close());
                return null;
            }
        }
        if (topic.isEmpty()) {
            // MQTT-3.3.2-1: a topic name must be at least one character long.
            log.warning(() -> "[PUBLISH] empty topic name, closing clientId=" + clientId);
            sessionCoordinator.rejectProtocolError(ctx, clientId);
            return null;
        }
        int qos = MqttProtocolSupport.normalizeQos(message.fixedHeader().qosLevel().value());
        int packetId = message.variableHeader().packetId();
        if (rejectInvalidPublishPacketId(ctx, clientId, qos, packetId)) {
            return null;
        }
        if (isPublishRateLimited(ctx, clientId, qos, packetId, topic)) {
            return null;
        }
        ClientSession session = requirePublishSession(ctx, clientId);
        if (session == null) {
            return null;
        }
        long expireAtMs = MqttProtocolSupport.extractMessageExpiryAtMs(publishProps);
        MqttProperties forwardableProps = MqttProtocolSupport.extractForwardablePublishProperties(publishProps);
        PublishContext publishContext = new PublishContext(
            clientId,
            session.username(),
            topic,
            RoutablePayload.retainSlice(message.payload()),
            qos,
            capByMaxQos(qos),
            packetId,
            message.fixedHeader().isRetain(),
            expireAtMs,
            forwardableProps,
            System.nanoTime()
        );
        return new PreparedPublish(session, publishContext);
    }

    private boolean rejectInvalidPublishPacketId(ChannelHandlerContext ctx, String clientId, int qos, int packetId) {
        if (qos <= 0 || packetId > 0) {
            return false;
        }
        log.warning(() -> "[PUBLISH] invalid packetId clientId=" + clientId + ", qos=" + qos);
        ctx.close();
        return true;
    }

    private ClientSession requirePublishSession(ChannelHandlerContext ctx, String clientId) {
        Optional<ClientSession> sessionOptional = sessionRegistry.get(clientId);
        if (sessionOptional.isPresent()) {
            return sessionOptional.get();
        }
        ctx.close();
        return null;
    }

    private AclDecision tryAuthorizePublishFast(ClientSession session, PublishContext publishContext) {
        if (MqttProtocolSupport.isClientPublishForbidden(publishContext.topic())
            || MqttProtocolSupport.isDashboardSession(session.clientId(), session.superuser())) {
            return AclDecision.DENY;
        }
        if (session.superuser()) {
            return AclDecision.ALLOW;
        }
        return aclAuthorizer.tryAuthorizeFast(new AclRequest(
            publishContext.clientId(),
            publishContext.username(),
            publishContext.topic(),
            AclAction.PUBLISH
        ));
    }

    private CompletableFuture<AclDecision> authorizePublishAsync(ClientSession session, PublishContext publishContext) {
        if (MqttProtocolSupport.isClientPublishForbidden(publishContext.topic())
            || MqttProtocolSupport.isDashboardSession(session.clientId(), session.superuser())) {
            return CompletableFuture.completedFuture(AclDecision.DENY);
        }
        if (session.superuser()) {
            return CompletableFuture.completedFuture(AclDecision.ALLOW);
        }
        AclRequest request = new AclRequest(
            publishContext.clientId(),
            publishContext.username(),
            publishContext.topic(),
            AclAction.PUBLISH
        );
        return publishAclExecutor.submitAsync(() -> aclAuthorizer.authorizeAsync(request));
    }

    private void completePublishAfterAcl(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        AclDecision decision,
        Throwable error
    ) {
        try {
            if (!ctx.channel().isActive()) {
                return;
            }
            long aclDurationNanos = System.nanoTime() - publishContext.aclStartedAtNanos();
            if (handlePublishAclError(ctx, publishContext, error, aclDurationNanos)) {
                return;
            }
            if (handlePublishAclDeny(ctx, publishContext, decision, aclDurationNanos)) {
                return;
            }
            completeAuthorizedPublish(ctx, publishContext, aclDurationNanos);
        } finally {
            publishContext.payload().release();
        }
    }

    private boolean handlePublishAclError(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        Throwable error,
        long aclDurationNanos
    ) {
        if (error == null) {
            return false;
        }
        securityPipelineMetrics.recordPublishAclError(aclDurationNanos, publishContext.clientId(), publishContext.topic(), error);
        log.log(Level.WARNING, "[ACL] async publish acl failed clientId=" + publishContext.clientId()
            + ", topic=" + publishContext.topic(), error);
        if (sessionCoordinator.isTracingEnabled()) {
            sessionCoordinator.traceEvent(
                "WARN", "mqtt_publish_denied", publishContext.clientId(),
                sessionCoordinator.resolveClientIp(ctx.channel()),
                sessionRegistry.get(publishContext.clientId()).map(ClientSession::username).orElse(""),
                publishContext.topic(), publishContext.qos(), publishContext.retain(), null,
                "reason=acl_error error=" + error.getMessage()
            );
        }
        handleDeniedPublish(ctx, publishContext.clientId(), publishContext.topic(), publishContext.qos(), publishContext.packetId());
        return true;
    }

    private boolean handlePublishAclDeny(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        AclDecision decision,
        long aclDurationNanos
    ) {
        if (decision == AclDecision.ALLOW) {
            return false;
        }
        securityPipelineMetrics.recordPublishAclDeny(aclDurationNanos, publishContext.clientId(), publishContext.topic());
        if (sessionCoordinator.isTracingEnabled()) {
            sessionCoordinator.traceEvent(
                "WARN", "mqtt_publish_denied", publishContext.clientId(),
                sessionCoordinator.resolveClientIp(ctx.channel()),
                sessionRegistry.get(publishContext.clientId()).map(ClientSession::username).orElse(""),
                publishContext.topic(), publishContext.qos(), publishContext.retain(), null,
                "reason=acl_denied"
            );
        }
        handleDeniedPublish(ctx, publishContext.clientId(), publishContext.topic(), publishContext.qos(), publishContext.packetId());
        return true;
    }

    private void handleDeniedPublish(ChannelHandlerContext ctx, String clientId, String topic, int qos, int packetId) {
        log.warning(() -> "[ACL] publish denied clientId=" + clientId + ", topic=" + topic);
        if (qos == 1) {
            ctx.writeAndFlush(MqttMessageBuilders.pubAck().packetId(packetId).build());
            return;
        }
        if (qos == 2) {
            ctx.writeAndFlush(MqttPacketFactory.buildPubRecMessage(packetId));
        }
    }

    private void completeAuthorizedPublish(
        ChannelHandlerContext ctx,
        PublishContext publishContext,
        long aclDurationNanos
    ) {
        securityPipelineMetrics.recordPublishAclAllow(aclDurationNanos, publishContext.clientId(), publishContext.topic());
        LogTraceManager tracer = sessionCoordinator.logTraceManager();
        if (tracer != null) {
            tracer.emitLazy(
                "INFO",
                "mqtt_publish_received",
                publishContext.clientId(),
                () -> sessionCoordinator.resolveClientIp(ctx.channel()),
                () -> sessionRegistry.get(publishContext.clientId()).map(ClientSession::username).orElse(""),
                publishContext.topic(),
                publishContext.effectiveQos(),
                publishContext.retain(),
                () -> publishContext.payload().toBytes(),
                () -> publishContext.packetId() >= 0 ? "packetId=" + publishContext.packetId() : ""
            );
        }
        if (publishContext.qos() == 2) {
            inflightManager.saveInboundQos2(
                publishContext.clientId(),
                publishContext.packetId(),
                publishContext.topic(),
                publishContext.payload().toBytes(),
                publishContext.retain(),
                publishContext.expireAtMs(),
                publishContext.mqtt5Properties()
            );
            ctx.writeAndFlush(MqttPacketFactory.buildPubRecMessage(publishContext.packetId()));
            return;
        }
        processApplicationPublish(
            publishContext.clientId(),
            publishContext.topic(),
            publishContext.payload(),
            publishContext.effectiveQos(),
            publishContext.retain(),
            publishContext.expireAtMs(),
            publishContext.mqtt5Properties()
        );
        log.fine(() -> "[PUBLISH] clientId=" + publishContext.clientId()
            + ", topic=" + publishContext.topic()
            + ", qos=" + publishContext.qos()
            + ", effectiveQos=" + publishContext.effectiveQos()
            + ", retain=" + publishContext.retain()
            + ", bytes=" + publishContext.payload().readableBytes());
        if (publishContext.qos() == 1) {
            ctx.writeAndFlush(MqttMessageBuilders.pubAck().packetId(publishContext.packetId()).build());
        }
    }

    private boolean isPublishRateLimited(ChannelHandlerContext ctx, String clientId, int qos, int packetId, String topic) {
        String limitedType = rateLimiter.checkPublish(
            clientId,
            sessionCoordinator.resolveClientIp(ctx.channel()),
            System.currentTimeMillis()
        );
        if (limitedType != null) {
            handleRateLimitedPublish(ctx, clientId, limitedType, qos, packetId, topic);
            return true;
        }
        return false;
    }

    private void handleRateLimitedPublish(
        ChannelHandlerContext ctx,
        String clientId,
        String type,
        int qos,
        int packetId,
        String topic
    ) {
        log.warning(() -> "[RATE_LIMIT] publish throttled type=" + type
            + ", clientId=" + clientId + ", topic=" + topic + ", qos=" + qos);
        if (qos == 1) {
            ctx.writeAndFlush(MqttMessageBuilders.pubAck().packetId(packetId).build());
            return;
        }
        if (qos == 2) {
            ctx.writeAndFlush(MqttPacketFactory.buildPubRecMessage(packetId));
        }
    }

    private int capByMaxQos(int qos) {
        return Math.min(MqttProtocolSupport.normalizeQos(qos), maxAllowedQos);
    }

    private record PublishContext(
        String clientId,
        String username,
        String topic,
        RoutablePayload payload,
        int qos,
        int effectiveQos,
        int packetId,
        boolean retain,
        long expireAtMs,
        MqttProperties mqtt5Properties,
        long aclStartedAtNanos
    ) {
    }

    private record PublishAclEvaluation(AclDecision decision, Throwable error) {
    }

    private record PreparedPublish(ClientSession session, PublishContext context) {
    }
}
