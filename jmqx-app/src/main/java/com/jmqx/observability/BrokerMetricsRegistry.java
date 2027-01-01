package com.jmqx.observability;

import com.jmqx.broker.core.SecurityPipelineMetrics;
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
        if (retainedMessageStore != null) {
            Gauge.builder("jmqx.retained.entries", retainedMessageStore, s -> s.metrics().entries())
                .register(this.registry);
            Gauge.builder("jmqx.retained.bytes", retainedMessageStore, s -> s.metrics().bytes())
                .register(this.registry);
            Gauge.builder("jmqx.retained.evicted", retainedMessageStore, s -> s.metrics().evictedCount())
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
