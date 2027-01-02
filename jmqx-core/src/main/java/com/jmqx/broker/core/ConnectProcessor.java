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
import com.jmqx.admin.AdminReporter;
import com.jmqx.broker.protocol.MqttPacketFactory;
import com.jmqx.broker.protocol.TopicAliasTable;
import com.jmqx.broker.qos.BrokerInflightManager;
import com.jmqx.broker.ratelimit.BrokerRateLimiter;
import com.jmqx.protocol.AuthDecision;
import com.jmqx.protocol.AuthResult;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.session.SessionState;
import com.jmqx.session.SessionStateManager;
import com.jmqx.spi.BrokerHookRegistry;
import com.jmqx.spi.ClientConnectedEvent;
import com.jmqx.store.session.PersistentSessionStore;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttConnectMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttProperties;
import io.netty.handler.codec.mqtt.MqttVersion;
import io.netty.handler.timeout.IdleStateHandler;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Handles MQTT CONNECT validation, rate limiting, blacklist checks, async authentication,
 * Will topic authorization, session takeover, persistent session restoration, and CONNACK.
 */
final class ConnectProcessor {
    private final SessionRegistry sessionRegistry;
    private final SessionStateManager sessionStateManager;
    private final BrokerInflightManager inflightManager;
    private final PublishRouter publishRouter;
    private final ClientAuthenticator clientAuthenticator;
    private final ClientBlacklist clientBlacklist;
    private final AclAuthorizer aclAuthorizer;
    private final BrokerRateLimiter rateLimiter;
    private final BrokerEventPublisher eventPublisher;
    private final AdminReporter adminReporter;
    private final VirtualThreadBulkheadExecutor connectAuthExecutor;
    private final VirtualThreadBulkheadExecutor publishAclExecutor;
    private final SecurityPipelineMetrics securityPipelineMetrics;
    private final BrokerSessionCoordinator sessionCoordinator;
    private final MqttProtocolSupport.InternalPublishCallback internalPublish;
    private final AtomicBoolean draining;
    private final String nodeId;
    private final int maxAllowedQos;
    private final boolean retainedEnabled;
    private final int maxWillPayloadBytes;
    private final BrokerHookRegistry hookRegistry;
    private final Logger log;

    ConnectProcessor(
        SessionRegistry sessionRegistry,
        SessionStateManager sessionStateManager,
        BrokerInflightManager inflightManager,
        PublishRouter publishRouter,
        ClientAuthenticator clientAuthenticator,
        ClientBlacklist clientBlacklist,
        AclAuthorizer aclAuthorizer,
        BrokerRateLimiter rateLimiter,
        BrokerEventPublisher eventPublisher,
        AdminReporter adminReporter,
        VirtualThreadBulkheadExecutor connectAuthExecutor,
        VirtualThreadBulkheadExecutor publishAclExecutor,
        SecurityPipelineMetrics securityPipelineMetrics,
        BrokerSessionCoordinator sessionCoordinator,
        MqttProtocolSupport.InternalPublishCallback internalPublish,
        AtomicBoolean draining,
        String nodeId,
        int maxAllowedQos,
        boolean retainedEnabled,
        int maxWillPayloadBytes,
        BrokerHookRegistry hookRegistry,
        Logger log
    ) {
        this.sessionRegistry = sessionRegistry;
        this.sessionStateManager = sessionStateManager;
        this.inflightManager = inflightManager;
        this.publishRouter = publishRouter;
        this.clientAuthenticator = clientAuthenticator;
        this.clientBlacklist = clientBlacklist;
        this.aclAuthorizer = aclAuthorizer;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
        this.adminReporter = adminReporter;
        this.connectAuthExecutor = connectAuthExecutor;
        this.publishAclExecutor = publishAclExecutor;
        this.securityPipelineMetrics = securityPipelineMetrics;
        this.sessionCoordinator = sessionCoordinator;
        this.internalPublish = internalPublish;
        this.draining = draining;
        this.nodeId = nodeId;
        this.maxAllowedQos = maxAllowedQos;
        this.retainedEnabled = retainedEnabled;
        this.maxWillPayloadBytes = maxWillPayloadBytes;
        this.hookRegistry = hookRegistry == null ? BrokerHookRegistry.empty() : hookRegistry;
        this.log = log;
    }

    void handleConnect(ChannelHandlerContext ctx, MqttConnectMessage message) {
        if (rejectDuplicateConnectWhilePending(ctx)) {
            return;
        }
        if (ctx.channel().attr(MqttProtocolSupport.CLIENT_ID).get() != null) {
            // MQTT-3.1.0-2: a second CONNECT on an established connection is a protocol violation.
            log.warning(() -> "[CONNECT] second CONNECT on an established connection, closing remote="
                + ctx.channel().remoteAddress());
            if (resolveMqttVersion(message) == MqttVersion.MQTT_5) {
                ctx.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(MqttProtocolSupport.PROTOCOL_ERROR));
            }
            ctx.close();
            return;
        }
        MqttVersion mqttVersion = validateConnectVersion(ctx, message);
        if (mqttVersion == null) {
            return;
        }
        boolean mqtt5 = mqttVersion == MqttVersion.MQTT_5;
        if (draining.get()) {
            log.fine(() -> "[CONNECT] rejected because node is draining, remote=" + ctx.channel().remoteAddress());
            rejectConnection(
                ctx,
                mqtt5
                    ? MqttConnectReturnCode.CONNECTION_REFUSED_SERVER_UNAVAILABLE_5
                    : MqttConnectReturnCode.CONNECTION_REFUSED_SERVER_UNAVAILABLE,
                mqtt5
            );
            return;
        }
        if (isConnectRateLimited(ctx, mqtt5)) {
            return;
        }
        boolean cleanStart = message.variableHeader().isCleanSession();
        String clientId = message.payload().clientIdentifier();
        boolean serverAssignedClientId = false;
        if (clientId == null || clientId.isBlank()) {
            // MQTT 3.1.1 §3.1.3.1 & MQTT 5.0 §3.1.3.1: allow zero-length ClientId when clean session/start
            // is true by assigning a unique server identifier (used by mosquitto_pub/sub -V 311 without -i).
            if ((mqtt5 || mqttVersion == MqttVersion.MQTT_3_1_1) && cleanStart) {
                clientId = "jmqx-" + UUID.randomUUID();
                serverAssignedClientId = true;
            } else {
                log.warning(() -> "[CONNECT] rejected empty clientId, remote=" + ctx.channel().remoteAddress());
                rejectConnection(
                    ctx,
                    mqtt5
                        ? MqttConnectReturnCode.CONNECTION_REFUSED_CLIENT_IDENTIFIER_NOT_VALID
                        : MqttConnectReturnCode.CONNECTION_REFUSED_IDENTIFIER_REJECTED,
                    mqtt5
                );
                return;
            }
        }
        PendingConnectContext connectContext = buildPendingConnectContext(
            ctx, message, mqttVersion, mqtt5, clientId, serverAssignedClientId
        );
        if (connectContext == null) {
            return;
        }
        if (rejectBlacklistedConnect(ctx, connectContext.clientId(), connectContext.clientIp(), mqtt5)) {
            return;
        }
        startConnectAuthentication(ctx, connectContext);
    }

    private boolean rejectDuplicateConnectWhilePending(ChannelHandlerContext ctx) {
        if (!ctx.channel().hasAttr(MqttProtocolSupport.CONNECT_IN_PROGRESS)
            || !Boolean.TRUE.equals(ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).get())) {
            return false;
        }
        log.warning(() -> "[CONNECT] duplicate CONNECT while authentication in progress, remote=" + ctx.channel().remoteAddress());
        ctx.close();
        return true;
    }

    private MqttVersion validateConnectVersion(ChannelHandlerContext ctx, MqttConnectMessage message) {
        MqttVersion mqttVersion = resolveMqttVersion(message);
        if (mqttVersion == null) {
            log.warning(() -> "[CONNECT] rejected unknown protocol version, remote=" + ctx.channel().remoteAddress()
                + ", version=" + message.variableHeader().version());
            rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_UNACCEPTABLE_PROTOCOL_VERSION, false);
            return null;
        }
        if (mqttVersion == MqttVersion.MQTT_5
            || mqttVersion == MqttVersion.MQTT_3_1
            || mqttVersion == MqttVersion.MQTT_3_1_1) {
            return mqttVersion;
        }
        log.warning(() -> "[CONNECT] rejected unsupported protocol version, remote=" + ctx.channel().remoteAddress()
            + ", version=" + message.variableHeader().version());
        rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_UNACCEPTABLE_PROTOCOL_VERSION, false);
        return null;
    }

    private PendingConnectContext buildPendingConnectContext(
        ChannelHandlerContext ctx,
        MqttConnectMessage message,
        MqttVersion mqttVersion,
        boolean mqtt5,
        String clientId,
        boolean serverAssignedClientId
    ) {
        if (rejectOversizeWillPayload(ctx, message, clientId, mqtt5)) {
            return null;
        }
        boolean cleanStart = message.variableHeader().isCleanSession();
        MqttProperties connectProps = mqtt5 ? message.variableHeader().properties() : MqttProperties.NO_PROPERTIES;
        int receiveMaximum = mqtt5
            ? MqttProtocolSupport.readIntProperty(
                connectProps, MqttProperties.MqttPropertyType.RECEIVE_MAXIMUM, SessionState.DEFAULT_RECEIVE_MAXIMUM)
            : SessionState.DEFAULT_RECEIVE_MAXIMUM;
        int maxPacketSize = mqtt5
            ? MqttProtocolSupport.readIntProperty(connectProps, MqttProperties.MqttPropertyType.MAXIMUM_PACKET_SIZE, 0)
            : 0;
        return new PendingConnectContext(
            mqttVersion,
            mqtt5,
            clientId,
            serverAssignedClientId,
            resolveConnectUsername(ctx, message, clientId),
            resolveConnectPassword(message),
            sessionCoordinator.resolveClientIp(ctx.channel()),
            resolveConnectionType(ctx.channel()),
            cleanStart,
            mqtt5
                ? resolveSessionExpiryIntervalSeconds(message)
                : (cleanStart ? MqttProtocolSupport.SESSION_EXPIRY_IMMEDIATE : sessionCoordinator.persistentSessionExpiry()),
            Math.max(message.variableHeader().keepAliveTimeSeconds(), 0),
            receiveMaximum,
            maxPacketSize,
            sessionCoordinator.resolveServiceNodeIp(ctx.channel()),
            buildWillMessage(message, mqtt5),
            System.nanoTime()
        );
    }

    private String resolveConnectUsername(ChannelHandlerContext ctx, MqttConnectMessage message, String clientId) {
        String username = MqttProtocolSupport.normalize(message.payload().userName());
        if (username == null) {
            username = MqttProtocolSupport.normalize(ctx.channel().attr(MqttProtocolSupport.WS_USERNAME).get());
        }
        return username == null ? clientId : username;
    }

    private String resolveConnectPassword(MqttConnectMessage message) {
        byte[] passwordBytes = message.payload().passwordInBytes();
        return passwordBytes == null ? null : new String(passwordBytes, StandardCharsets.UTF_8);
    }

    private String resolveConnectionType(Channel channel) {
        String connectionType = MqttProtocolSupport.normalize(channel.attr(MqttProtocolSupport.CONNECTION_TYPE).get());
        return connectionType == null ? "mqtt" : connectionType;
    }

    private boolean rejectOversizeWillPayload(
        ChannelHandlerContext ctx,
        MqttConnectMessage message,
        String clientId,
        boolean mqtt5
    ) {
        if (!isWillPayloadTooLarge(message)) {
            return false;
        }
        log.warning(() -> "[CONNECT] rejected oversize will payload, clientId=" + clientId
            + ", maxWillPayloadBytes=" + maxWillPayloadBytes);
        if (sessionCoordinator.isTracingEnabled()) {
            sessionCoordinator.traceEvent(
                "WARN", "mqtt_connect_failed", clientId, sessionCoordinator.resolveClientIp(ctx.channel()),
                message.payload().userName(), "", 0, false, null,
                "reason=will_payload_too_large max=" + maxWillPayloadBytes
            );
        }
        rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED, mqtt5);
        return true;
    }

    private boolean rejectBlacklistedConnect(ChannelHandlerContext ctx, String clientId, String clientIp, boolean mqtt5) {
        if (!clientBlacklist.isBlocked(clientId, clientIp)) {
            return false;
        }
        log.warning(() -> "[CONNECT] blacklisted client rejected, clientId=" + clientId + ", clientIp=" + clientIp);
        if (sessionCoordinator.isTracingEnabled()) {
            sessionCoordinator.traceEvent("WARN", "mqtt_connect_failed", clientId, clientIp, "", "", 0, false, null,
                "reason=blacklisted");
        }
        rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED, mqtt5);
        return true;
    }

    private void startConnectAuthentication(ChannelHandlerContext ctx, PendingConnectContext connectContext) {
        AuthResult fastResult;
        try {
            fastResult = clientAuthenticator.tryAuthenticateFast(
                connectContext.clientId(),
                connectContext.username(),
                connectContext.password()
            );
        } catch (Throwable throwable) {
            completeConnectAfterAuth(ctx, connectContext, null, throwable);
            return;
        }
        if (fastResult != null) {
            completeConnectAfterAuth(ctx, connectContext, fastResult, null);
            return;
        }
        ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).set(true);
        authenticateConnectAsync(connectContext).whenComplete((authResult, error) ->
            MqttProtocolSupport.executeOnEventLoop(
                ctx, () -> completeConnectAfterAuth(ctx, connectContext, authResult, error)
            )
        );
    }

    private CompletableFuture<AuthResult> authenticateConnectAsync(PendingConnectContext connectContext) {
        return connectAuthExecutor.submitAsync(() ->
            clientAuthenticator.authenticateAsync(
                connectContext.clientId(),
                connectContext.username(),
                connectContext.password()
            )
        );
    }

    private void completeConnectAfterAuth(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        Throwable error
    ) {
        if (!ctx.channel().isActive()) {
            ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).set(false);
            return;
        }
        long authDurationNanos = System.nanoTime() - connectContext.authStartedAtNanos();
        if (handleFailedConnectAuthentication(ctx, connectContext, authResult, error, authDurationNanos)) {
            ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).set(false);
            return;
        }
        if (connectContext.willMessage() == null) {
            ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).set(false);
            finalizeSuccessfulConnect(ctx, connectContext, authResult, authDurationNanos);
            return;
        }
        if (MqttProtocolSupport.isClientPublishForbidden(connectContext.willMessage().topic())) {
            ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).set(false);
            refuseWillTopic(ctx, connectContext, "will topic is reserved for the broker", null);
            return;
        }
        if (authResult.superuser()) {
            ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).set(false);
            finalizeSuccessfulConnect(ctx, connectContext, authResult, authDurationNanos);
            return;
        }
        authorizeWillPublish(ctx, connectContext, authResult, authDurationNanos);
    }

    private void authorizeWillPublish(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos
    ) {
        AclRequest request = new AclRequest(
            connectContext.clientId(),
            connectContext.username(),
            connectContext.willMessage().topic(),
            AclAction.PUBLISH
        );
        AclDecision fastDecision;
        try {
            fastDecision = aclAuthorizer.tryAuthorizeFast(request);
        } catch (Throwable throwable) {
            completeConnectAfterWillAcl(ctx, connectContext, authResult, authDurationNanos, null, throwable);
            return;
        }
        if (fastDecision != null) {
            completeConnectAfterWillAcl(ctx, connectContext, authResult, authDurationNanos, fastDecision, null);
            return;
        }
        publishAclExecutor.submitAsync(() -> aclAuthorizer.authorizeAsync(request)).whenComplete((decision, error) ->
            MqttProtocolSupport.executeOnEventLoop(
                ctx,
                () -> completeConnectAfterWillAcl(ctx, connectContext, authResult, authDurationNanos, decision, error)
            )
        );
    }

    private void completeConnectAfterWillAcl(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos,
        AclDecision decision,
        Throwable error
    ) {
        ctx.channel().attr(MqttProtocolSupport.CONNECT_IN_PROGRESS).set(false);
        if (!ctx.channel().isActive()) {
            return;
        }
        if (error == null && decision == AclDecision.ALLOW) {
            finalizeSuccessfulConnect(ctx, connectContext, authResult, authDurationNanos);
            return;
        }
        refuseWillTopic(ctx, connectContext, "will topic not authorized", error);
    }

    private void refuseWillTopic(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        String reason,
        Throwable error
    ) {
        String willTopic = connectContext.willMessage().topic();
        if (sessionCoordinator.isTracingEnabled()) {
            sessionCoordinator.traceEvent(
                "WARN", "mqtt_connect_failed", connectContext.clientId(), connectContext.clientIp(),
                connectContext.username(), willTopic, 0, false, null,
                "reason=" + reason.replace(' ', '_') + " error=" + (error == null ? "" : error.getMessage())
            );
        }
        if (error != null) {
            log.log(Level.WARNING, "[CONNECT] will ACL check failed clientId=" + connectContext.clientId()
                + ", willTopic=" + willTopic, error);
        } else {
            log.warning("[CONNECT] refused (" + reason + ") clientId=" + connectContext.clientId()
                + ", username=" + connectContext.username() + ", willTopic=" + willTopic);
        }
        rejectConnection(
            ctx,
            connectContext.mqtt5()
                ? MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED_5
                : MqttConnectReturnCode.CONNECTION_REFUSED_NOT_AUTHORIZED,
            connectContext.mqtt5()
        );
    }

    private boolean handleFailedConnectAuthentication(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        Throwable error,
        long authDurationNanos
    ) {
        if (error == null && authResult != null && authResult.decision() == AuthDecision.ALLOW) {
            return false;
        }
        if (error != null) {
            securityPipelineMetrics.recordConnectAuthError(authDurationNanos, connectContext.clientId(), error);
            if (sessionCoordinator.isTracingEnabled()) {
                sessionCoordinator.traceEvent(
                    "WARN", "mqtt_connect_failed", connectContext.clientId(), connectContext.clientIp(),
                    connectContext.username(), "", 0, false, null, "reason=auth_error error=" + error.getMessage()
                );
            }
            log.log(Level.WARNING, "[CONNECT] async auth failed clientId=" + connectContext.clientId(), error);
        } else {
            securityPipelineMetrics.recordConnectAuthFailure(authDurationNanos, connectContext.clientId());
            if (sessionCoordinator.isTracingEnabled()) {
                sessionCoordinator.traceEvent(
                    "WARN", "mqtt_connect_failed", connectContext.clientId(), connectContext.clientIp(),
                    connectContext.username(), "", 0, false, null, "reason=auth_failed"
                );
            }
            log.warning("[CONNECT] auth failed clientId=" + connectContext.clientId()
                + ", username=" + connectContext.username());
        }
        rejectConnection(
            ctx,
            connectContext.mqtt5()
                ? MqttConnectReturnCode.CONNECTION_REFUSED_BAD_USERNAME_OR_PASSWORD
                : MqttConnectReturnCode.CONNECTION_REFUSED_BAD_USER_NAME_OR_PASSWORD,
            connectContext.mqtt5()
        );
        return true;
    }

    private void finalizeSuccessfulConnect(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos
    ) {
        sessionCoordinator.withSessionLock(
            connectContext.clientId(),
            () -> finalizeSuccessfulConnectLocked(ctx, connectContext, authResult, authDurationNanos)
        );
    }

    private void finalizeSuccessfulConnectLocked(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        AuthResult authResult,
        long authDurationNanos
    ) {
        securityPipelineMetrics.recordConnectAuthSuccess(authDurationNanos, connectContext.clientId());
        sessionCoordinator.supersedePreviousSession(connectContext.clientId());
        PersistentSessionStore store = sessionCoordinator.persistentSessionStore();
        Optional<PersistentSessionStore.PersistedSession> persistedSession = Optional.empty();
        if (connectContext.cleanStart()) {
            store.delete(connectContext.clientId());
        } else {
            persistedSession = store.load(connectContext.clientId());
        }
        boolean sessionPresent = persistedSession.isPresent()
            || sessionCoordinator.hasPersistedSession(connectContext.clientId(), connectContext.cleanStart());
        if (persistedSession.isPresent()) {
            sessionCoordinator.restorePersistedSubscriptions(connectContext.clientId(), persistedSession.get());
        }
        sessionStateManager.onConnect(
            connectContext.clientId(),
            connectContext.cleanStart(),
            connectContext.sessionExpirySeconds(),
            connectContext.receiveMaximum(),
            connectContext.maxPacketSize()
        );
        if (!connectContext.cleanStart() || connectContext.sessionExpirySeconds() > 0L) {
            sessionCoordinator.persistSessionSnapshot(connectContext.clientId(), connectContext.sessionExpirySeconds(), 0L);
        }
        prepareConnectedChannel(ctx.channel(), connectContext);
        updateChannelIdleStateHandler(ctx, connectContext.keepAliveSeconds());
        writeSuccessfulConnAck(ctx, connectContext, sessionPresent);
        // Resumed messages count toward the new Receive Maximum (MQTT-4.9.0-1).
        inflightManager.restoreInflightState(
            connectContext.clientId(),
            sessionPresent,
            ctx.channel(),
            sessionStateManager.receiveMaximum(connectContext.clientId())
        );
        Instant connectedAt = Instant.now();
        registerConnectedSession(ctx.channel(), connectContext, authResult, connectedAt);
        if (sessionPresent) {
            publishRouter.drainQueuedMessages(connectContext.clientId(), ctx.channel());
        }
        eventPublisher.publishClientConnected(
            connectContext.clientId(),
            connectContext.clientIp(),
            connectContext.username(),
            connectContext.connectionType(),
            connectContext.serviceNodeIp(),
            connectContext.keepAliveSeconds(),
            (topic, payload, qos) -> internalPublish.publish("system", topic, payload, qos, false)
        );
        if (!hookRegistry.isEmpty()) {
            hookRegistry.fireClientConnected(new ClientConnectedEvent(
                connectContext.clientId(),
                connectContext.username(),
                connectContext.clientIp(),
                connectContext.connectionType(),
                connectContext.mqttVersion().name(),
                connectContext.cleanStart(),
                connectContext.keepAliveSeconds(),
                connectedAt.toEpochMilli()
            ));
        }
        adminReporter.upsertClientSession(
            connectContext.clientId(),
            nodeId,
            connectContext.clientIp(),
            connectContext.keepAliveSeconds(),
            connectContext.connectionType(),
            connectContext.username(),
            connectedAt.toEpochMilli()
        );
        sessionCoordinator.scheduleClientSubscriptionsSync(connectContext.clientId());
        if (sessionCoordinator.isTracingEnabled()) {
            sessionCoordinator.traceEvent(
                "INFO", "mqtt_connected", connectContext.clientId(), connectContext.clientIp(),
                connectContext.username(), "", 0, false, null,
                "protocol=" + (connectContext.mqtt5() ? "MQTT_5" : "MQTT_3_1_1")
                    + " cleanStart=" + connectContext.cleanStart()
                    + " keepAlive=" + connectContext.keepAliveSeconds()
                    + " sessionPresent=" + sessionPresent
            );
        }
        logAcceptedConnect(connectContext);
    }

    private void updateChannelIdleStateHandler(ChannelHandlerContext ctx, int keepAliveSeconds) {
        if (ctx.pipeline().get("idle-state") == null) {
            return;
        }
        int readerIdleSeconds = keepAliveSeconds <= 0 ? 0 : (int) Math.ceil(keepAliveSeconds * 1.5);
        ctx.pipeline().replace("idle-state", "idle-state", new IdleStateHandler(readerIdleSeconds, 0, 0));
    }

    private void prepareConnectedChannel(Channel channel, PendingConnectContext connectContext) {
        channel.attr(MqttProtocolSupport.CLIENT_ID).set(connectContext.clientId());
        channel.attr(MqttProtocolSupport.CLEAN_START).set(connectContext.cleanStart());
        channel.attr(MqttProtocolSupport.GRACEFUL_DISCONNECT).set(false);
        channel.attr(MqttProtocolSupport.TOPIC_ALIAS_TABLE).set(
            connectContext.mqtt5() ? new TopicAliasTable(MqttProtocolSupport.DEFAULT_TOPIC_ALIAS_MAXIMUM) : null
        );
        sessionCoordinator.applyWillMessageState(channel, connectContext.clientId(), connectContext.willMessage());
    }

    private void writeSuccessfulConnAck(
        ChannelHandlerContext ctx,
        PendingConnectContext connectContext,
        boolean sessionPresent
    ) {
        if (connectContext.mqtt5()) {
            ctx.writeAndFlush(MqttMessageBuilders.connAck()
                .sessionPresent(sessionPresent)
                .returnCode(MqttConnectReturnCode.CONNECTION_ACCEPTED)
                .properties(buildConnAckProperties(connectContext))
                .build());
            return;
        }
        ctx.writeAndFlush(MqttMessageBuilders.connAck()
            .sessionPresent(sessionPresent)
            .returnCode(MqttConnectReturnCode.CONNECTION_ACCEPTED)
            .build());
    }

    private MqttProperties buildConnAckProperties(PendingConnectContext connectContext) {
        MqttProperties properties = new MqttProperties();
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL.value(),
            (int) Math.max(0L, Math.min(Integer.MAX_VALUE, connectContext.sessionExpirySeconds()))
        ));
        if (connectContext.serverAssignedClientId()) {
            properties.add(new MqttProperties.StringProperty(
                MqttProperties.MqttPropertyType.ASSIGNED_CLIENT_IDENTIFIER.value(),
                connectContext.clientId()
            ));
        }
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.TOPIC_ALIAS_MAXIMUM.value(),
            MqttProtocolSupport.DEFAULT_TOPIC_ALIAS_MAXIMUM
        ));
        // MQTT 5.0 §3.2.2.3.3: when Receive Maximum is omitted, the protocol default is 65535.
        // Eclipse Paho MQTT v5 1.2.5 decodes property 0x21 using signed readShort(), turning
        // 0xFFFF into -1 and rejecting every publish with MqttException(32202). Omitting the
        // default preserves full 65535 capacity and avoids that interop failure.
        if (SessionState.DEFAULT_RECEIVE_MAXIMUM < 65535) {
            properties.add(new MqttProperties.IntegerProperty(
                MqttProperties.MqttPropertyType.RECEIVE_MAXIMUM.value(),
                SessionState.DEFAULT_RECEIVE_MAXIMUM
            ));
        }
        if (maxAllowedQos < 2) {
            properties.add(new MqttProperties.IntegerProperty(
                MqttProperties.MqttPropertyType.MAXIMUM_QOS.value(),
                maxAllowedQos
            ));
        }
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.RETAIN_AVAILABLE.value(),
            retainedEnabled ? 1 : 0
        ));
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.WILDCARD_SUBSCRIPTION_AVAILABLE.value(), 1
        ));
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.SUBSCRIPTION_IDENTIFIER_AVAILABLE.value(), 1
        ));
        properties.add(new MqttProperties.IntegerProperty(
            MqttProperties.MqttPropertyType.SHARED_SUBSCRIPTION_AVAILABLE.value(), 1
        ));
        return properties;
    }

    private void registerConnectedSession(
        Channel channel,
        PendingConnectContext connectContext,
        AuthResult authResult,
        Instant connectedAt
    ) {
        sessionRegistry.register(new ClientSession(
            connectContext.clientId(),
            channel,
            connectContext.connectionType(),
            connectContext.cleanStart(),
            connectContext.sessionExpirySeconds(),
            connectContext.username(),
            connectContext.serviceNodeIp(),
            connectContext.keepAliveSeconds(),
            authResult.superuser(),
            connectedAt,
            connectContext.mqttVersion()
        ));
        sessionCoordinator.applyGlobalClientOnlineAfterLocalConnect(connectContext.clientId(), connectedAt.toEpochMilli());
    }

    private WillMessage buildWillMessage(MqttConnectMessage connectMessage, boolean mqtt5) {
        if (!connectMessage.variableHeader().isWillFlag()) {
            return null;
        }
        String topic = connectMessage.payload().willTopic();
        if (topic == null || topic.isBlank()) {
            return null;
        }
        byte[] payload = connectMessage.payload().willMessageInBytes();
        if (payload == null) {
            payload = new byte[0];
        }
        int qos = Math.min(MqttProtocolSupport.normalizeQos(connectMessage.variableHeader().willQos()), maxAllowedQos);
        boolean retain = connectMessage.variableHeader().isWillRetain();
        long willDelaySeconds = 0L;
        long messageExpirySeconds = 0L;
        if (mqtt5) {
            MqttProperties willProps = connectMessage.payload().willProperties();
            willDelaySeconds = MqttProtocolSupport.readLongProperty(
                willProps, MqttProperties.MqttPropertyType.WILL_DELAY_INTERVAL, 0L);
            messageExpirySeconds = MqttProtocolSupport.readLongProperty(
                willProps, MqttProperties.MqttPropertyType.PUBLICATION_EXPIRY_INTERVAL, 0L);
        }
        return new WillMessage(topic, payload.clone(), qos, retain, willDelaySeconds, messageExpirySeconds);
    }

    private boolean isWillPayloadTooLarge(MqttConnectMessage connectMessage) {
        if (connectMessage == null || connectMessage.payload() == null || !connectMessage.variableHeader().isWillFlag()) {
            return false;
        }
        byte[] payload = connectMessage.payload().willMessageInBytes();
        return (payload == null ? 0 : payload.length) > maxWillPayloadBytes;
    }

    private void rejectConnection(ChannelHandlerContext ctx, MqttConnectReturnCode returnCode, boolean mqtt5) {
        MqttMessageBuilders.ConnAckBuilder builder = MqttMessageBuilders.connAck()
            .sessionPresent(false)
            .returnCode(returnCode);
        if (mqtt5) {
            builder.properties(MqttProperties.NO_PROPERTIES);
        }
        ctx.writeAndFlush(builder.build()).addListener(future -> ctx.close());
    }

    private static MqttVersion resolveMqttVersion(MqttConnectMessage message) {
        if (message == null || message.variableHeader() == null) {
            return null;
        }
        try {
            return MqttVersion.fromProtocolNameAndLevel(
                message.variableHeader().name(),
                (byte) message.variableHeader().version()
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private static long resolveSessionExpiryIntervalSeconds(MqttConnectMessage message) {
        if (message == null || message.variableHeader() == null || message.variableHeader().properties() == null) {
            return MqttProtocolSupport.SESSION_EXPIRY_IMMEDIATE;
        }
        return MqttProtocolSupport.readLongProperty(
            message.variableHeader().properties(),
            MqttProperties.MqttPropertyType.SESSION_EXPIRY_INTERVAL,
            MqttProtocolSupport.SESSION_EXPIRY_IMMEDIATE
        );
    }

    private boolean isConnectRateLimited(ChannelHandlerContext ctx, boolean mqtt5) {
        String limitedType = rateLimiter.checkConnect(
            sessionCoordinator.resolveClientIp(ctx.channel()),
            System.currentTimeMillis()
        );
        if (limitedType != null) {
            log.warning(() -> "[RATE_LIMIT] connect throttled type=" + limitedType
                + ", remote=" + ctx.channel().remoteAddress());
            rejectConnection(ctx, MqttConnectReturnCode.CONNECTION_REFUSED_SERVER_UNAVAILABLE, mqtt5);
            return true;
        }
        return false;
    }

    private void logAcceptedConnect(PendingConnectContext connectContext) {
        if (!log.isLoggable(Level.FINE)) {
            return;
        }
        log.fine("[CONNECT] accepted clientId=" + connectContext.clientId()
            + ", connectionType=" + connectContext.connectionType()
            + ", username=" + connectContext.username()
            + ", serviceNodeIp=" + connectContext.serviceNodeIp()
            + ", protocol=" + connectContext.mqttVersion()
            + ", cleanStart=" + connectContext.cleanStart()
            + ", sessionExpirySeconds=" + connectContext.sessionExpirySeconds()
            + ", keepAliveSeconds=" + connectContext.keepAliveSeconds());
    }

    private record PendingConnectContext(
        MqttVersion mqttVersion,
        boolean mqtt5,
        String clientId,
        boolean serverAssignedClientId,
        String username,
        String password,
        String clientIp,
        String connectionType,
        boolean cleanStart,
        long sessionExpirySeconds,
        int keepAliveSeconds,
        int receiveMaximum,
        int maxPacketSize,
        String serviceNodeIp,
        WillMessage willMessage,
        long authStartedAtNanos
    ) {
    }
}
