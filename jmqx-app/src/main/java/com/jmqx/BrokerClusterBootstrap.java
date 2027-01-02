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

import com.jmqx.admin.embedded.AdminStateRepository;
import com.jmqx.admin.embedded.BuiltInDatabaseUserService;
import com.jmqx.broker.core.AsyncClusterMessageDispatcher;
import com.jmqx.broker.core.ClusterMessageDispatcher;
import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.ClusterRoleProvider;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.cluster.MetadataReplicator;
import com.jmqx.cluster.NodeRole;
import com.jmqx.cluster.consensus.ConsensusEngine;
import com.jmqx.cluster.consensus.ConsensusSnapshotMetrics;
import com.jmqx.cluster.consensus.SofaJraftConsensusEngine;
import com.jmqx.cluster.core.MetadataSnapshot;
import com.jmqx.cluster.membership.ClusterMember;
import com.jmqx.cluster.membership.ClusterMembershipHeartbeatService;
import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.cluster.netty.NettyClusterMessageTransport;
import com.jmqx.cluster.netty.NettyMetadataCommandGateway;
import com.jmqx.cluster.netty.NettyMetadataCoreServer;
import com.jmqx.cluster.netty.NettyMetadataReplicantSyncClient;
import com.jmqx.protocol.ClientAuthenticator;
import com.jmqx.protocol.ClientBlacklist;
import com.jmqx.router.global.GlobalSubscriptionRegistry;
import com.jmqx.session.SessionRegistry;
import com.jmqx.store.retained.RetainedMessageStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Bootstraps cluster consensus/replication metadata runtime, cross-node message transport,
 * and dynamic membership heartbeats.
 */
final class BrokerClusterBootstrap {
    private BrokerClusterBootstrap() {
    }

    static JmqxApplication.MetadataRuntime startMetadataRuntime(
        BrokerStartupContext.StartupContext context,
        RetainedMessageStore retainedMessageStore,
        JmqxApplication.SecurityRuntime securityRuntime,
        JmqxApplication.BridgeRuntime bridgeRuntime,
        ClusterMembershipRegistry membershipRegistry
    ) {
        JmqxApplication.MetadataRuntime metadataRuntime = buildMetadataRuntime(
            context.clusterRoleProvider(),
            context.globalSubscriptionRegistry(),
            context.adminSyncSettings().clusterId(),
            context.sessionRegistry(),
            retainedMessageStore,
            securityRuntime.adminStateRepository(),
            securityRuntime.builtInDatabaseUserService(),
            securityRuntime.clientAuthenticator(),
            securityRuntime.clientBlacklist(),
            membershipRegistry,
            (clusterId, securityConfig) -> BrokerConfigApplier.applyRuntimeSecurityConfig(
                context.authProperties(),
                context.aclProperties(),
                securityRuntime.authProvider(),
                securityRuntime.aclAuthorizer(),
                securityConfig
            ),
            (clusterId, clusterConfig) -> {
            },
            (clusterId, bridgeConfig) -> BrokerConfigApplier.applyRuntimeBridgeConfig(
                context.bridgeProperties(),
                bridgeRuntime.messageBridge(),
                bridgeRuntime.brokerMessageHandlerRef().get(),
                bridgeConfig
            ),
            context.clusterSettings().coreBindHost(),
            context.clusterSettings().coreBindPort(),
            context.clusterSettings().clusterRequestTimeoutMs(),
            context.clusterSettings().clusterReplayMaxEvents(),
            context.clusterSettings().raftGroupId(),
            context.clusterSettings().raftRouteShards(),
            context.clusterSettings().raftSessionShards(),
            context.clusterSettings().raftServerId(),
            context.clusterSettings().raftInitialConf(),
            context.clusterSettings().raftDataPath(),
            context.clusterSettings().raftElectionTimeoutMs(),
            context.clusterSettings().raftSnapshotIntervalSecs(),
            context.clusterSettings().clusterReconnectBackoffMs(),
            context.clusterSettings().clusterAckBatchSize(),
            context.clusterSettings().clusterAckFlushIntervalMs(),
            context.clusterSettings().clusterReplicantMaxInFlightEvents(),
            context.clusterSettings().clusterReplicantPushBatchSize(),
            context.clusterSettings().clusterNodeDownCleanupDelayMs()
        );
        metadataRuntime.replicator().start();
        return metadataRuntime;
    }

    static JmqxApplication.ClusterDispatchRuntime buildClusterDispatchRuntime(BrokerStartupContext.StartupContext context) {
        NettyClusterMessageTransport transport = new NettyClusterMessageTransport(
            context.clusterRoleProvider().nodeId(),
            context.clusterSettings().clusterMessageBindHost(),
            context.clusterSettings().clusterMessageBindPort(),
            context.clusterSettings().clusterRequestTimeoutMs(),
            context.clusterSettings().clusterNodeEndpoints(),
            context.clusterSettings().clusterMessageStripesPerPeer()
        );
        ClusterMessageDispatcher syncDispatcher = buildSyncClusterMessageDispatcher(transport);
        if (!context.clusterDispatchAsyncSettings().enabled()) {
            return new JmqxApplication.ClusterDispatchRuntime(transport, syncDispatcher, null);
        }
        AsyncClusterMessageDispatcher asyncDispatcher = new AsyncClusterMessageDispatcher(
            syncDispatcher,
            context.clusterDispatchAsyncSettings().queueCapacity(),
            context.clusterDispatchAsyncSettings().workerCount(),
            context.clusterDispatchAsyncSettings().enqueueTimeoutMs()
        );
        return new JmqxApplication.ClusterDispatchRuntime(transport, asyncDispatcher, asyncDispatcher);
    }

    static ClusterMembershipHeartbeatService startMembershipHeartbeat(
        BrokerStartupContext.StartupContext context,
        ClusterMembershipRegistry membershipRegistry,
        JmqxApplication.MetadataRuntime metadataRuntime,
        JmqxApplication.ClusterDispatchRuntime clusterDispatchRuntime
    ) {
        String localNodeId = context.clusterRoleProvider().nodeId();
        membershipRegistry.addListener(new ClusterMembershipRegistry.MembershipListener() {
            @Override
            public void onMemberUpsert(ClusterMember member) {
                if (member != null && !localNodeId.equals(member.nodeId()) && member.messageEndpoint() != null) {
                    clusterDispatchRuntime.transport().updateNodeEndpoint(member.nodeId(), member.messageEndpoint());
                }
            }

            @Override
            public void onMemberRemoved(String nodeId) {
                if (nodeId == null || localNodeId.equals(nodeId)) {
                    return;
                }
                clusterDispatchRuntime.transport().removeNodeEndpoint(nodeId);
                // Route cleanup keys off the membership lease rather than the metadata sync channel.
                Consumer<String> nodeDownHandler = metadataRuntime.nodeDownHandler();
                if (nodeDownHandler != null) {
                    nodeDownHandler.accept(nodeId);
                }
            }
        });
        if (!context.clusterSettings().membershipEnabled()) {
            return null;
        }
        String advertiseMsgEndpoint = context.clusterSettings().clusterMessageAdvertiseEndpoint();
        if (advertiseMsgEndpoint == null || advertiseMsgEndpoint.isBlank()) {
            advertiseMsgEndpoint = BrokerStartupContext.resolveLocalNodeIp() + ":"
                + context.clusterSettings().clusterMessageBindPort();
        }
        String rpcEndpoint = context.clusterRoleProvider().role() == NodeRole.CORE
            ? BrokerStartupContext.resolveLocalNodeIp() + ":" + context.clusterSettings().coreBindPort()
            : "";
        ClusterMembershipHeartbeatService heartbeat = new ClusterMembershipHeartbeatService(
            localNodeId,
            context.clusterRoleProvider().role(),
            advertiseMsgEndpoint,
            rpcEndpoint,
            metadataRuntime.gateway(),
            membershipRegistry,
            context.clusterSettings().membershipHeartbeatIntervalMs(),
            context.clusterSettings().membershipLeaseTtlMs()
        );
        heartbeat.start();
        return heartbeat;
    }

    private static ClusterMessageDispatcher buildSyncClusterMessageDispatcher(NettyClusterMessageTransport transport) {
        return (topic, payload, publishQos, targetPlans) -> {
            if (targetPlans == null || targetPlans.isEmpty()) {
                return;
            }
            targetPlans.forEach((targetNodeId, target) -> transport.dispatch(
                topic, payload, publishQos, targetNodeId, target.includeNormal(), target.sharedGroups()
            ));
        };
    }

    private static JmqxApplication.MetadataRuntime buildMetadataRuntime(
        ClusterRoleProvider clusterRoleProvider,
        GlobalSubscriptionRegistry globalSubscriptionRegistry,
        String localClusterId,
        SessionRegistry sessionRegistry,
        RetainedMessageStore retainedMessageStore,
        AdminStateRepository adminStateRepository,
        BuiltInDatabaseUserService builtInDatabaseUserService,
        ClientAuthenticator clientAuthenticator,
        ClientBlacklist clientBlacklist,
        ClusterMembershipRegistry membershipRegistry,
        JmqxMetadataProjectionHandlers.AdminSecurityConfigApplier adminSecurityConfigApplier,
        JmqxMetadataProjectionHandlers.AdminClusterConfigApplier adminClusterConfigApplier,
        JmqxMetadataProjectionHandlers.AdminBridgeConfigApplier adminBridgeConfigApplier,
        String coreBindHost,
        int coreBindPort,
        int clusterRequestTimeoutMs,
        int clusterReplayMaxEvents,
        String raftGroupId,
        int raftRouteShards,
        int raftSessionShards,
        String raftServerId,
        String raftInitialConf,
        String raftDataPath,
        int raftElectionTimeoutMs,
        int raftSnapshotIntervalSecs,
        int clusterReconnectBackoffMs,
        int clusterAckBatchSize,
        int clusterAckFlushIntervalMs,
        int clusterReplicantMaxInFlightEvents,
        int clusterReplicantPushBatchSize,
        int clusterNodeDownCleanupDelayMs
    ) {
        JmqxMetadataProjectionHandlers handlers = new JmqxMetadataProjectionHandlers(
            globalSubscriptionRegistry,
            localClusterId,
            sessionRegistry,
            retainedMessageStore,
            adminStateRepository,
            builtInDatabaseUserService,
            clientAuthenticator,
            clientBlacklist,
            adminSecurityConfigApplier,
            adminClusterConfigApplier,
            adminBridgeConfigApplier
        );
        handlers.setMembershipRegistry(membershipRegistry);
        ClusterMetadataCommandApplier commandApplier = new ClusterMetadataCommandApplier(
            clusterRoleProvider.nodeId(),
            handlers::applyRouteSubscriptionCommand,
            handlers::applyClientOnlineCommand,
            handlers::applyRetainedCommand,
            handlers::applyAdminSecurityConfigCommand,
            handlers::applyAdminClusterConfigCommand,
            handlers::applyAdminBridgeConfigCommand,
            handlers::applyBuiltInUserCommand,
            handlers::applyAdminBlacklistCommand,
            handlers::applyClusterMembershipCommand
        );
        if (clusterRoleProvider.role() == NodeRole.CORE) {
            ConsensusEngine consensusEngine = new SofaJraftConsensusEngine(
                raftGroupId,
                raftServerId,
                raftInitialConf,
                raftDataPath,
                raftRouteShards,
                raftSessionShards,
                raftElectionTimeoutMs,
                raftSnapshotIntervalSecs,
                clusterRequestTimeoutMs
            );
            consensusEngine.registerApplier(commandApplier::apply);
            NettyMetadataCoreServer coreServer = new NettyMetadataCoreServer(
                coreBindHost,
                coreBindPort,
                consensusEngine,
                () -> buildRouteSnapshot(globalSubscriptionRegistry),
                clusterReplayMaxEvents,
                clusterReplicantMaxInFlightEvents,
                clusterReplicantPushBatchSize,
                clusterNodeDownCleanupDelayMs
            );
            coreServer.setNodeAlivePredicate(nodeId -> {
                ClusterMember member = membershipRegistry.get(nodeId);
                return member != null && !member.isExpired(System.currentTimeMillis());
            });
            consensusEngine.registerApplier(coreServer);
            MetadataCommandGateway coreWriteGateway = buildCoreWriteGateway(
                consensusEngine, clusterRoleProvider.coreEndpoints(), clusterRequestTimeoutMs
            );
            return new JmqxApplication.MetadataRuntime(
                coreWriteGateway,
                new CompositeMetadataReplicator(consensusEngine, coreServer),
                commandApplier,
                coreServer::onNodeDown,
                consensusEngine::snapshotMetrics
            );
        }
        MetadataCommandGateway gateway = new NettyMetadataCommandGateway(
            clusterRoleProvider.coreEndpoints(),
            clusterRequestTimeoutMs
        );
        MetadataReplicator replicator = new NettyMetadataReplicantSyncClient(
            clusterRoleProvider.nodeId(),
            clusterRoleProvider.coreEndpoints(),
            clusterReconnectBackoffMs,
            clusterAckBatchSize,
            clusterAckFlushIntervalMs,
            commandApplier::apply,
            globalSubscriptionRegistry::clear
        );
        return new JmqxApplication.MetadataRuntime(
            gateway, replicator, commandApplier, null, () -> ConsensusSnapshotMetrics.EMPTY
        );
    }

    private static MetadataCommandGateway buildCoreWriteGateway(
        ConsensusEngine localGateway,
        Set<String> coreEndpoints,
        int clusterRequestTimeoutMs
    ) {
        if (localGateway == null) {
            throw new IllegalArgumentException("localGateway is null");
        }
        MetadataCommandGateway remoteGateway = new NettyMetadataCommandGateway(coreEndpoints, clusterRequestTimeoutMs);
        return new MetadataCommandGateway() {
            @Override
            public long submit(MetadataCommand command) {
                long localCommitted = localGateway.submit(command);
                return localCommitted >= 0 ? localCommitted : remoteGateway.submit(command);
            }

            @Override
            public long submitBatch(List<MetadataCommand> commands) {
                long localCommitted = localGateway.submitBatch(commands);
                return localCommitted >= 0 ? localCommitted : remoteGateway.submitBatch(commands);
            }

            @Override
            public String leaderEndpoint(MetadataCommand command) {
                return localGateway.leaderEndpoint(command);
            }

            @Override
            public void close() {
                remoteGateway.close();
            }
        };
    }

    private static MetadataSnapshot buildRouteSnapshot(GlobalSubscriptionRegistry globalSubscriptionRegistry) {
        // Read the base log index before copying routes so concurrent events stay idempotent.
        long baseLogIndex = globalSubscriptionRegistry.appliedLogIndex();
        Map<String, Set<String>> nodeToTopicKeys = globalSubscriptionRegistry.snapshotNodeToTopicKeys();
        List<MetadataCommand> commands = new ArrayList<>();
        nodeToTopicKeys.forEach((nodeId, topicKeys) -> {
            if (nodeId == null || nodeId.isBlank() || topicKeys == null || topicKeys.isEmpty()) {
                return;
            }
            for (String topicKey : topicKeys) {
                ParsedTopicKey parsed = ParsedTopicKey.parse(topicKey);
                if (parsed == null) {
                    continue;
                }
                commands.add(new MetadataCommand(
                    "route.subscription", "register", parsed.topicFilter(), parsed.sharedGroup(), nodeId
                ));
            }
        });
        return new MetadataSnapshot(baseLogIndex, commands);
    }

    private static final class CompositeMetadataReplicator implements MetadataReplicator {
        private final MetadataReplicator first;
        private final MetadataReplicator second;
        private final AtomicBoolean started = new AtomicBoolean(false);

        private CompositeMetadataReplicator(MetadataReplicator first, MetadataReplicator second) {
            this.first = first;
            this.second = second;
        }

        @Override
        public void start() {
            if (!started.compareAndSet(false, true)) {
                return;
            }
            first.start();
            try {
                second.start();
            } catch (Exception exception) {
                started.set(false);
                first.stop();
                throw exception;
            }
        }

        @Override
        public void stop() {
            if (!started.compareAndSet(true, false)) {
                return;
            }
            try {
                second.stop();
            } finally {
                first.stop();
            }
        }
    }

    /** Parses a global route snapshot topic key into normal or shared routing fields. */
    record ParsedTopicKey(String topicFilter, String sharedGroup) {
        private static final String NORMAL_PREFIX = "n|";
        private static final String SHARED_PREFIX = "s|";

        static ParsedTopicKey parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            if (raw.startsWith(NORMAL_PREFIX)) {
                String topicFilter = raw.substring(NORMAL_PREFIX.length());
                return topicFilter.isBlank() ? null : new ParsedTopicKey(topicFilter, null);
            }
            if (raw.startsWith(SHARED_PREFIX)) {
                String remaining = raw.substring(SHARED_PREFIX.length());
                int idx = remaining.indexOf('|');
                if (idx <= 0 || idx >= remaining.length() - 1) {
                    return null;
                }
                String group = remaining.substring(0, idx);
                String topicFilter = remaining.substring(idx + 1);
                return (group.isBlank() || topicFilter.isBlank()) ? null : new ParsedTopicKey(topicFilter, group);
            }
            return null;
        }
    }
}
