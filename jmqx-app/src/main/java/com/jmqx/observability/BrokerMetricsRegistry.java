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

package com.jmqx.observability;

import com.jmqx.broker.core.SecurityPipelineMetrics;
import com.jmqx.cluster.consensus.ConsensusSnapshotMetrics;
import com.jmqx.cluster.membership.ClusterMembershipRegistry;
import com.jmqx.rule.RuleEngine;
import com.jmqx.session.SessionRegistry;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.transport.ConnectionMetrics;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.jvm.ClassLoaderMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics;
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import java.util.function.Supplier;

/**
 * Unified Micrometer + Prometheus observability metrics registry.
 * Exposes JVM (including Generational ZGC pauses), connection/session, byte traffic, retained storage, security pipeline, cluster membership, and rule engine metrics.
 */
public final class BrokerMetricsRegistry implements AutoCloseable {
    private final PrometheusMeterRegistry registry;
    private final JvmGcMetrics jvmGcMetrics;
    private final Supplier<SecurityPipelineMetrics.Snapshot> securityMetricsSupplier;
    private volatile Supplier<ClusterForwardMetricsSnapshot> clusterForwardMetricsSupplier;
    private volatile Supplier<ConsensusSnapshotMetrics> raftSnapshotMetricsSupplier;

    public BrokerMetricsRegistry(
        String nodeId,
        String role,
        ConnectionMetrics connectionMetrics,
        SessionRegistry sessionRegistry,
        RetainedMessageStore retainedMessageStore,
        Supplier<SecurityPipelineMetrics.Snapshot> securityMetricsSupplier,
        ClusterMembershipRegistry membershipRegistry,
        RuleEngine ruleEngine,
        GracefulDrainController drainController
    ) {
        this.registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        this.registry.config().commonTags(
            "node", nodeId == null || nodeId.isBlank() ? "node-1" : nodeId,
            "role", role == null || role.isBlank() ? "CORE" : role
        );

        new ClassLoaderMetrics().bindTo(this.registry);
        new JvmMemoryMetrics().bindTo(this.registry);
        this.jvmGcMetrics = new JvmGcMetrics();
        this.jvmGcMetrics.bindTo(this.registry);
        new ProcessorMetrics().bindTo(this.registry);
        new JvmThreadMetrics().bindTo(this.registry);

        if (connectionMetrics != null) {
            Gauge.builder("jmqx.connections.active", connectionMetrics, ConnectionMetrics::getActiveConnections)
                .register(this.registry);
            Gauge.builder("jmqx.bytes.inbound", connectionMetrics, ConnectionMetrics::getInboundBytes)
                .register(this.registry);
            Gauge.builder("jmqx.bytes.outbound", connectionMetrics, ConnectionMetrics::getOutboundBytes)
                .register(this.registry);
        }
        if (sessionRegistry != null) {
            Gauge.builder("jmqx.sessions.active", sessionRegistry, r -> r.list().size())
                .register(this.registry);
        }
        // Failures the broker survives but that mean acknowledged data was not, or is no longer, held.
        Gauge.builder("jmqx.storage.rocksdb.write_failures", com.jmqx.store.rocksdb.RocksDbWriteFailures.COUNT,
                java.util.concurrent.atomic.AtomicLong::get).register(this.registry);
        if (retainedMessageStore != null) {
            Gauge.builder("jmqx.retained.entries", retainedMessageStore, s -> s.metrics().entries())
                .register(this.registry);
            Gauge.builder("jmqx.retained.bytes", retainedMessageStore, s -> s.metrics().bytes())
                .register(this.registry);
            Gauge.builder("jmqx.retained.evicted", retainedMessageStore, s -> s.metrics().evictedCount())
                .register(this.registry);
            Gauge.builder("jmqx.retained.rejected_too_large", retainedMessageStore, s -> s.metrics().rejectedTooLargeCount())
                .register(this.registry);
            Gauge.builder("jmqx.retained.rejected_capacity", retainedMessageStore, s -> s.metrics().rejectedCapacityCount())
                .register(this.registry);
        }
        this.securityMetricsSupplier = securityMetricsSupplier;
        if (this.securityMetricsSupplier != null) {
            Gauge.builder("jmqx.security.auth.success", this.securityMetricsSupplier, s -> {
                SecurityPipelineMetrics.Snapshot snap = s.get();
                return snap == null ? 0 : snap.connectAuthSuccess();
            }).strongReference(true).register(this.registry);
            Gauge.builder("jmqx.security.auth.failure", this.securityMetricsSupplier, s -> {
                SecurityPipelineMetrics.Snapshot snap = s.get();
                return snap == null ? 0 : snap.connectAuthFailure();
            }).strongReference(true).register(this.registry);
            Gauge.builder("jmqx.security.auth.error", this.securityMetricsSupplier, s -> {
                SecurityPipelineMetrics.Snapshot snap = s.get();
                return snap == null ? 0 : snap.connectAuthError();
            }).strongReference(true).register(this.registry);
            Gauge.builder("jmqx.security.acl.allow", this.securityMetricsSupplier, s -> {
                SecurityPipelineMetrics.Snapshot snap = s.get();
                return snap == null ? 0 : snap.publishAclAllow();
            }).strongReference(true).register(this.registry);
            Gauge.builder("jmqx.security.acl.deny", this.securityMetricsSupplier, s -> {
                SecurityPipelineMetrics.Snapshot snap = s.get();
                return snap == null ? 0 : snap.publishAclDeny();
            }).strongReference(true).register(this.registry);
        }
        if (membershipRegistry != null) {
            Gauge.builder("jmqx.cluster.members.active", membershipRegistry,
                    m -> m.activeMembers(System.currentTimeMillis()).size())
                .register(this.registry);
        }
        if (ruleEngine != null) {
            Gauge.builder("jmqx.rules.count", ruleEngine, e -> e.listRules().size())
                .register(this.registry);
        }
        if (drainController != null) {
            Gauge.builder("jmqx.node.draining", drainController, d -> d.isDraining() ? 1 : 0)
                .register(this.registry);
        }
    }

    /**
     * Delivery-loss counters of the broker core, registered once the handler exists.
     *
     * @param qos0DroppedNotWritable QoS 0 messages dropped because a subscriber's socket buffer was full
     * @param inflightAbandoned      QoS 1/2 messages abandoned after exhausting their retries
     * @param clusterFramesDropped   cluster frames dropped for a peer that kept not draining
     */
    public void registerDeliveryLossCounters(
        Supplier<Number> qos0DroppedNotWritable,
        Supplier<Number> inflightAbandoned,
        Supplier<Number> clusterFramesDropped
    ) {
        Gauge.builder("jmqx.broker.publish.dropped_not_writable", qos0DroppedNotWritable, s -> s.get().longValue())
            .register(this.registry);
        Gauge.builder("jmqx.broker.inflight.abandoned_after_retries", inflightAbandoned, s -> s.get().longValue())
            .register(this.registry);
        Gauge.builder("jmqx.cluster.frames.dropped_slow_peer", clusterFramesDropped, s -> s.get().longValue())
            .register(this.registry);
    }

    public record ClusterForwardMetricsSnapshot(long dispatched, long dropped, int queueSize) {
    }

    public void bindClusterForwardMetrics(Supplier<ClusterForwardMetricsSnapshot> supplier) {
        if (supplier == null) {
            return;
        }
        this.clusterForwardMetricsSupplier = supplier;
        Gauge.builder("jmqx.cluster.forward.dispatched", supplier, s -> {
            ClusterForwardMetricsSnapshot snap = s.get();
            return snap == null ? 0 : snap.dispatched();
        }).strongReference(true).register(this.registry);
        Gauge.builder("jmqx.cluster.forward.dropped", supplier, s -> {
            ClusterForwardMetricsSnapshot snap = s.get();
            return snap == null ? 0 : snap.dropped();
        }).strongReference(true).register(this.registry);
        Gauge.builder("jmqx.cluster.forward.queue.size", supplier, s -> {
            ClusterForwardMetricsSnapshot snap = s.get();
            return snap == null ? 0 : snap.queueSize();
        }).strongReference(true).register(this.registry);
    }

    public void bindRaftSnapshotMetrics(Supplier<ConsensusSnapshotMetrics> supplier) {
        if (supplier == null) {
            return;
        }
        this.raftSnapshotMetricsSupplier = supplier;
        Gauge.builder("jmqx.cluster.raft.snapshot.save.success", supplier, s -> {
            ConsensusSnapshotMetrics snap = s.get();
            return snap == null ? 0 : snap.saveSuccessCount();
        }).strongReference(true).register(this.registry);
        Gauge.builder("jmqx.cluster.raft.snapshot.save.failure", supplier, s -> {
            ConsensusSnapshotMetrics snap = s.get();
            return snap == null ? 0 : snap.saveFailureCount();
        }).strongReference(true).register(this.registry);
        Gauge.builder("jmqx.cluster.raft.snapshot.load.success", supplier, s -> {
            ConsensusSnapshotMetrics snap = s.get();
            return snap == null ? 0 : snap.loadSuccessCount();
        }).strongReference(true).register(this.registry);
        Gauge.builder("jmqx.cluster.raft.snapshot.entries", supplier, s -> {
            ConsensusSnapshotMetrics snap = s.get();
            return snap == null ? 0 : snap.lastSnapshotEntries();
        }).strongReference(true).register(this.registry);
    }

    public PrometheusMeterRegistry registry() {
        return registry;
    }

    public String scrape() {
        return registry.scrape();
    }

    @Override
    public void close() {
        try {
            jvmGcMetrics.close();
        } catch (Exception ignored) {
        }
        registry.close();
    }
}
