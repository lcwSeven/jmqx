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

package com.jmqx.cluster.membership;

import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;
import com.jmqx.cluster.MetadataReplicator;
import com.jmqx.cluster.NodeRole;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Dynamic cluster membership heartbeat lease service.
 * Periodically reports this node's address, role, and draining state to {@code raft-control}, and evicts expired members.
 */
public final class ClusterMembershipHeartbeatService implements MetadataReplicator {
    private static final Logger LOG = Logger.getLogger(ClusterMembershipHeartbeatService.class.getName());

    private final String localNodeId;
    private final NodeRole role;
    private final String messageEndpoint;
    private final String rpcEndpoint;
    private final MetadataCommandGateway gateway;
    private final ClusterMembershipRegistry registry;
    private final long heartbeatIntervalMs;
    private final long leaseTtlMs;
    private final AtomicBoolean draining = new AtomicBoolean(false);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ScheduledExecutorService scheduler;

    public ClusterMembershipHeartbeatService(
        String localNodeId,
        NodeRole role,
        String messageEndpoint,
        String rpcEndpoint,
        MetadataCommandGateway gateway,
        ClusterMembershipRegistry registry,
        long heartbeatIntervalMs,
        long leaseTtlMs
    ) {
        this.localNodeId = localNodeId;
        this.role = role == null ? NodeRole.CORE : role;
        this.messageEndpoint = messageEndpoint;
        this.rpcEndpoint = rpcEndpoint;
        this.gateway = gateway;
        this.registry = registry;
        this.heartbeatIntervalMs = Math.max(500L, heartbeatIntervalMs);
        this.leaseTtlMs = Math.max(this.heartbeatIntervalMs * 2L, leaseTtlMs);
    }

    public void setDraining(boolean draining) {
        this.draining.set(draining);
        if (running.get()) {
            sendHeartbeatSafe();
        }
    }

    public boolean isDraining() {
        return draining.get();
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "jmqx-membership-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        this.scheduler.scheduleAtFixedRate(
            this::sendHeartbeatSafe,
            0L,
            heartbeatIntervalMs,
            TimeUnit.MILLISECONDS
        );
        LOG.info(() -> "[CLUSTER][MEMBERSHIP] heartbeat started nodeId=" + localNodeId
            + ", role=" + role + ", messageEndpoint=" + messageEndpoint
            + ", intervalMs=" + heartbeatIntervalMs + ", leaseTtlMs=" + leaseTtlMs);
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        try {
            gateway.submit(new MetadataCommand(
                ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE,
                "remove",
                localNodeId,
                null,
                localNodeId
            ));
        } catch (Exception ignored) {
        }
        LOG.info("[CLUSTER][MEMBERSHIP] heartbeat stopped nodeId=" + localNodeId);
    }

    private void sendHeartbeatSafe() {
        try {
            long now = System.currentTimeMillis();
            ClusterMember member = new ClusterMember(
                localNodeId,
                role,
                messageEndpoint,
                rpcEndpoint,
                draining.get(),
                now,
                now + leaseTtlMs
            );
            registry.upsert(member);
            gateway.submit(new MetadataCommand(
                ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE,
                "upsert",
                localNodeId,
                member.encodeValue(),
                localNodeId
            ));
            registry.evictExpired(now);
        } catch (Exception exception) {
            LOG.fine(() -> "[CLUSTER][MEMBERSHIP] heartbeat failed: " + exception.getMessage());
        }
    }
}
