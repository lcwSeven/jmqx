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
import com.jmqx.common.SharedSubscription;
import com.jmqx.common.TopicFilterValidator;
import com.jmqx.router.SharedSubscriptionManager;
import com.jmqx.router.SubscriptionOptions;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import com.jmqx.session.SessionState;
import com.jmqx.session.SessionStateManager;
import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttFixedHeader;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageIdVariableHeader;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttSubAckMessage;
import io.netty.handler.codec.mqtt.MqttSubAckPayload;
import io.netty.handler.codec.mqtt.MqttSubscribeMessage;
import io.netty.handler.codec.mqtt.MqttSubscriptionOption;
import io.netty.handler.codec.mqtt.MqttTopicSubscription;
import io.netty.handler.codec.mqtt.MqttUnsubscribeMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Handles MQTT SUBSCRIBE and UNSUBSCRIBE packets, including ACL authorization,
 * topic filter validation, shared-subscription registration, retained replay,
 * and persistent session snapshot updates.
 */
final class SubscriptionProcessor {
    private final SessionRegistry sessionRegistry;
    private final SubscriptionRegistry subscriptionRegistry;
    private final SharedSubscriptionManager sharedSubscriptionManager;
    private final SessionStateManager sessionStateManager;
    private final RetainedMessageStore retainedMessageStore;
    private final PublishRouter publishRouter;
    private final AclAuthorizer aclAuthorizer;
    private final VirtualThreadBulkheadExecutor publishAclExecutor;
    private final BrokerSessionCoordinator sessionCoordinator;
    private final int maxAllowedQos;
    private final int maxSubscriptionsPerClient;
    private final boolean retainedEnabled;
    private final Logger log;

    SubscriptionProcessor(
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        SharedSubscriptionManager sharedSubscriptionManager,
        SessionStateManager sessionStateManager,
        RetainedMessageStore retainedMessageStore,
        PublishRouter publishRouter,
        AclAuthorizer aclAuthorizer,
        VirtualThreadBulkheadExecutor publishAclExecutor,
        BrokerSessionCoordinator sessionCoordinator,
        int maxAllowedQos,
        int maxSubscriptionsPerClient,
        boolean retainedEnabled,
        Logger log
    ) {
        this.sessionRegistry = sessionRegistry;
        this.subscriptionRegistry = subscriptionRegistry;
        this.sharedSubscriptionManager = sharedSubscriptionManager;
        this.sessionStateManager = sessionStateManager;
        this.retainedMessageStore = retainedMessageStore;
        this.publishRouter = publishRouter;
        this.aclAuthorizer = aclAuthorizer;
        this.publishAclExecutor = publishAclExecutor;
        this.sessionCoordinator = sessionCoordinator;
        this.maxAllowedQos = maxAllowedQos;
        this.maxSubscriptionsPerClient = maxSubscriptionsPerClient;
        this.retainedEnabled = retainedEnabled;
        this.log = log;
    }

    void handleSubscribe(ChannelHandlerContext ctx, MqttSubscribeMessage message) {
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        if (clientId == null) {
            ctx.close();
            return;
        }

        List<MqttTopicSubscription> topicSubscriptions = message.payload().topicSubscriptions();
        int messageId = message.variableHeader().messageId();
        int subscriptionId = MqttProtocolSupport.extractSubscriptionIdentifier(message);
        if (topicSubscriptions == null || topicSubscriptions.isEmpty()) {
            applySubscribeAfterAcl(ctx, clientId, messageId, subscriptionId, Collections.emptyList(), new AclDecision[0]);
            return;
        }

        Optional<ClientSession> sessionOptional = sessionRegistry.get(clientId);
        boolean superuser = sessionOptional.map(ClientSession::superuser).orElse(false);
        String username = sessionOptional.map(ClientSession::username).orElse(null);
        Map<String, Integer> existingSubscriptions = subscriptionRegistry.findSubscriptions(clientId);
        boolean atSubscriptionLimit = existingSubscriptions.size() >= maxSubscriptionsPerClient;

        int size = topicSubscriptions.size();
        AclDecision[] decisions = new AclDecision[size];
        List<CompletableFuture<Void>> asyncChecks = null;
        for (int i = 0; i < size; i++) {
            String topicFilter = topicSubscriptions.get(i).topicFilter();
            if (atSubscriptionLimit && !existingSubscriptions.containsKey(topicFilter)) {
                decisions[i] = AclDecision.DENY;
                continue;
            }
            if (superuser) {
                decisions[i] = MqttProtocolSupport.isDashboardSession(clientId, true)
                    && !MqttProtocolSupport.isDashboardFeedTopic(topicFilter)
                    ? AclDecision.DENY
                    : AclDecision.ALLOW;
                continue;
            }
            String normalizedFilter = SharedSubscription.normalizeTopicFilter(topicFilter);
            AclRequest aclRequest = new AclRequest(clientId, username, normalizedFilter, AclAction.SUBSCRIBE);
            AclDecision fastDecision;
            try {
                fastDecision = aclAuthorizer.tryAuthorizeFast(aclRequest);
            } catch (Throwable throwable) {
                log.log(Level.WARNING, "[ACL] fast subscribe acl failed clientId=" + clientId
                    + ", topicFilter=" + topicFilter, throwable);
                fastDecision = AclDecision.DENY;
            }
            if (fastDecision != null) {
                decisions[i] = fastDecision;
                continue;
            }
            if (asyncChecks == null) {
                asyncChecks = new ArrayList<>(size - i);
            }
            final int index = i;
            asyncChecks.add(
                publishAclExecutor.submitAsync(() -> aclAuthorizer.authorizeAsync(aclRequest))
                    .handle((decision, error) -> {
                        if (error != null) {
                            log.log(Level.WARNING, "[ACL] async subscribe acl failed clientId=" + clientId
                                + ", topicFilter=" + topicFilter, error);
                            decisions[index] = AclDecision.DENY;
                        } else {
                            decisions[index] = decision == AclDecision.ALLOW ? AclDecision.ALLOW : AclDecision.DENY;
                        }
                        return null;
                    })
            );
        }

        if (asyncChecks == null) {
            applySubscribeAfterAcl(ctx, clientId, messageId, subscriptionId, topicSubscriptions, decisions);
            return;
        }

        CompletableFuture.allOf(asyncChecks.toArray(new CompletableFuture[0]))
            .whenComplete((ignored, error) -> MqttProtocolSupport.executeOnEventLoop(ctx, () -> {
                if (!ctx.channel().isActive()) {
                    return;
                }
                applySubscribeAfterAcl(ctx, clientId, messageId, subscriptionId, topicSubscriptions, decisions);
            }));
    }

    private void applySubscribeAfterAcl(
        ChannelHandlerContext ctx,
        String clientId,
        int messageId,
        int subscriptionId,
        List<MqttTopicSubscription> topicSubscriptions,
        AclDecision[] decisions
    ) {
        Map<String, Integer> existingSubscriptions = subscriptionRegistry.findSubscriptions(clientId);
        int projectedSubscriptionCount = existingSubscriptions.size();
        Set<String> packetNewSubscriptions = new LinkedHashSet<>();
        List<Integer> grantedQos = new ArrayList<>(topicSubscriptions.size());
        Set<String> retainedReplayFilters = retainedEnabled ? new LinkedHashSet<>() : Collections.emptySet();
        boolean tracing = sessionCoordinator.isTracingEnabled();
        String traceClientIp = tracing ? sessionCoordinator.resolveClientIp(ctx.channel()) : "";
        String traceUsername = tracing ? sessionRegistry.get(clientId).map(ClientSession::username).orElse("") : "";

        for (int i = 0; i < topicSubscriptions.size(); i++) {
            MqttTopicSubscription subscription = topicSubscriptions.get(i);
            String topicFilter = subscription.topicFilter();
            String normalizedFilter = SharedSubscription.normalizeTopicFilter(topicFilter);
            TopicFilterValidator.Result validity = TopicFilterValidator.validateSubscriptionFilter(topicFilter);
            if (validity != TopicFilterValidator.Result.OK) {
                grantedQos.add(MqttProtocolSupport.SUBACK_TOPIC_FILTER_INVALID);
                if (tracing) {
                    sessionCoordinator.traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=invalid_topic_filter_" + validity.name());
                }
                log.warning(() -> "[SUBSCRIBE] refused invalid topic filter clientId=" + clientId
                    + ", topicFilter=" + topicFilter + ", reason=" + validity);
                continue;
            }
            // MQTT-3.8.3-4: No Local is not defined for shared subscriptions.
            SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
            if (shared != null && subscription.option() != null && subscription.option().isNoLocal()) {
                grantedQos.add(MqttProtocolSupport.SUBACK_SHARED_NOT_SUPPORTED);
                log.warning(() -> "[SUBSCRIBE] refused No Local on a shared subscription clientId=" + clientId
                    + ", topicFilter=" + topicFilter);
                continue;
            }
            boolean isExisting = existingSubscriptions.containsKey(topicFilter) || packetNewSubscriptions.contains(topicFilter);
            if (!isExisting && projectedSubscriptionCount >= maxSubscriptionsPerClient) {
                grantedQos.add(MqttQoS.FAILURE.value());
                if (tracing) {
                    sessionCoordinator.traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=max_subscriptions_exceeded");
                }
                log.warning(() -> "[SUBSCRIBE] rejected by maxSubscriptionsPerClient, clientId=" + clientId
                    + ", topicFilter=" + topicFilter + ", limit=" + maxSubscriptionsPerClient);
                continue;
            }
            if (decisions[i] != AclDecision.ALLOW) {
                grantedQos.add(MqttQoS.FAILURE.value());
                if (tracing) {
                    sessionCoordinator.traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=acl_denied");
                }
                log.warning(() -> "[ACL] subscribe denied clientId=" + clientId + ", topicFilter=" + topicFilter);
                continue;
            }
            MqttSubscriptionOption rawOption = subscription.option();
            int qos = Math.min(subscription.qualityOfService().value(), 2);
            int effectiveQos = Math.min(MqttProtocolSupport.normalizeQos(qos), maxAllowedQos);
            boolean noLocal = rawOption != null && rawOption.isNoLocal();
            boolean retainAsPublished = rawOption != null && rawOption.isRetainAsPublished();
            int retainHandling = rawOption == null ? 0 : rawOption.retainHandling().value();
            SubscriptionOptions options = new SubscriptionOptions(
                effectiveQos, noLocal, retainAsPublished, retainHandling, subscriptionId
            );
            if (shared != null && !sharedSubscriptionManager.register(shared.group(), clientId)) {
                grantedQos.add(MqttQoS.FAILURE.value());
                if (tracing) {
                    sessionCoordinator.traceEvent("WARN", "mqtt_subscribe_denied", clientId, traceClientIp, traceUsername,
                        topicFilter, 0, false, null, "reason=shared_group_limit group=" + shared.group());
                }
                log.warning(() -> "[SHARED] subscribe rejected by group limit clientId=" + clientId
                    + ", group=" + shared.group() + ", topicFilter=" + topicFilter);
                continue;
            }
            boolean firstLocal = subscriptionRegistry.subscribeAndCheckFirst(clientId, topicFilter, options);
            if (firstLocal) {
                sessionCoordinator.applyGlobalRegisterAfterLocal(topicFilter);
            }
            if (!isExisting) {
                packetNewSubscriptions.add(topicFilter);
                projectedSubscriptionCount++;
            }
            grantedQos.add(effectiveQos);
            // MQTT 5.0 Retain Handling: 0=always, 1=only if new subscription, 2=never.
            if (retainedEnabled && (retainHandling == 0 || (retainHandling == 1 && !isExisting))) {
                retainedReplayFilters.add(normalizedFilter);
            }
            if (tracing) {
                sessionCoordinator.traceEvent("INFO", "mqtt_subscribed", clientId, traceClientIp, traceUsername,
                    topicFilter, effectiveQos, false, null,
                    "grantedQos=" + effectiveQos + " noLocal=" + noLocal
                        + (shared != null ? " sharedGroup=" + shared.group() : ""));
            }
            log.fine(() -> "[SUBSCRIBE] clientId=" + clientId + ", topicFilter=" + topicFilter
                + ", qos=" + qos + ", effectiveQos=" + effectiveQos
                + ", noLocal=" + noLocal + ", retainAsPublished=" + retainAsPublished
                + ", retainHandling=" + retainHandling + ", subId=" + subscriptionId);
        }

        // Built directly because Netty's builder only supports QoS levels and generic 0x80 failure.
        ctx.write(new MqttSubAckMessage(
            new MqttFixedHeader(MqttMessageType.SUBACK, false, MqttQoS.AT_MOST_ONCE, false, 0),
            MqttMessageIdVariableHeader.from(messageId),
            new MqttSubAckPayload(grantedQos)
        ));
        if (retainedEnabled && !retainedReplayFilters.isEmpty()) {
            replayRetainedBatch(ctx.channel(), retainedReplayFilters);
        }
        ctx.flush();
        SessionState subState = sessionStateManager.get(clientId);
        if (subState != null && subState.isPersistent()) {
            sessionCoordinator.persistSessionSnapshot(clientId, subState.sessionExpiryIntervalSeconds(), 0L);
        }
        sessionCoordinator.scheduleClientSubscriptionsSync(clientId);
    }

    void handleUnsubscribe(ChannelHandlerContext ctx, MqttUnsubscribeMessage message) {
        String clientId = MqttProtocolSupport.currentClientId(ctx.channel());
        if (clientId == null) {
            ctx.close();
            return;
        }
        List<String> topics = message.payload().topics();
        topics.forEach(topicFilter -> {
            SharedSubscription.Parsed shared = SharedSubscription.parse(topicFilter);
            if (shared != null) {
                sharedSubscriptionManager.unregister(shared.group(), clientId);
            }
        });
        Set<String> lastLocalTopics = subscriptionRegistry.unsubscribeBatchAndCollectLast(clientId, topics);
        lastLocalTopics.forEach(sessionCoordinator::applyGlobalUnregisterAfterLocal);
        // MQTT-3.10.4: MQTT 5 UNSUBACK carries one reason code per unsubscribed filter.
        if (sessionCoordinator.isMqtt5Session(clientId)) {
            MqttMessageBuilders.UnsubAckBuilder unsubAck = MqttMessageBuilders.unsubAck()
                .packetId(message.variableHeader().messageId());
            for (int i = 0; i < topics.size(); i++) {
                unsubAck.addReasonCode((short) 0x00);
            }
            ctx.writeAndFlush(unsubAck.build());
        } else {
            ctx.writeAndFlush(MqttMessageBuilders.unsubAck().packetId(message.variableHeader().messageId()).build());
        }
        SessionState unsubState = sessionStateManager.get(clientId);
        if (unsubState != null && unsubState.isPersistent()) {
            sessionCoordinator.persistSessionSnapshot(clientId, unsubState.sessionExpiryIntervalSeconds(), 0L);
        }
        sessionCoordinator.scheduleClientSubscriptionsSync(clientId);
        if (sessionCoordinator.isTracingEnabled() && topics != null) {
            String unsubIp = sessionCoordinator.resolveClientIp(ctx.channel());
            String unsubUser = sessionRegistry.get(clientId).map(ClientSession::username).orElse("");
            for (String topicFilter : topics) {
                sessionCoordinator.traceEvent("INFO", "mqtt_unsubscribed", clientId, unsubIp, unsubUser,
                    topicFilter, 0, false, null, "");
            }
        }
        log.fine(() -> "[UNSUBSCRIBE] clientId=" + clientId + ", topics=" + topics);
    }

    private void replayRetainedBatch(Channel channel, Set<String> topicFilters) {
        if (channel == null || !channel.isActive() || topicFilters == null || topicFilters.isEmpty()) {
            return;
        }
        String clientId = MqttProtocolSupport.currentClientId(channel);
        for (String topicFilter : topicFilters) {
            if (topicFilter == null || topicFilter.isBlank()) {
                continue;
            }
            List<RetainedMessage> retainedMessages = retainedMessageStore.findByTopicFilter(topicFilter);
            for (RetainedMessage retained : retainedMessages) {
                publishRouter.replayRetained(clientId, retained);
            }
        }
    }
}
