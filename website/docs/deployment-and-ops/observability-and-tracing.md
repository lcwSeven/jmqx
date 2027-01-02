---
sidebar_position: 5
title: "Observability, Prometheus Metrics & Live Tracing"
description: "Complete Prometheus /metrics reference (all 28 jmqx_* metrics plus JVM/ZGC), the 12-panel Grafana dashboard, Alertmanager rules, and live log tracing workflows."
---

Every JMQX node exposes health probes, a Micrometer-backed Prometheus scrape endpoint, and bounded live event tracing on its admin HTTP/HTTPS port (`18081` by default). For interactive exploration of every REST endpoint mentioned here, open the **[REST API Explorer](/api)**.

## 1. Probes & Observability Architecture {#obs-architecture}

| Endpoint | Success | Non-Ready / Failure | Purpose |
| --- | --- | --- | --- |
| `GET /healthz` | `200 {"status":"UP"}` | Process down | Kubernetes `livenessProbe`. Always succeeds while the HTTP server is responsive. |
| `GET /readyz` | `200 {"status":"READY"}` | `503 STARTING` / `503 DRAINING` | Kubernetes `readinessProbe`. Returns `remainingSessions` during graceful drain. |
| `GET /metrics` | `200 text/plain; version=0.0.4` | `503 metrics unavailable` | Prometheus scrape endpoint containing all `jmqx_*` gauges and JVM/ZGC binders. |
| `/api/v2/traces/*` | `200 application/json` | `400` / `404` / `503` | Bounded, live packet/event tracing authenticated via Admin Console `Bearer` token or HTTP Basic. |

```mermaid
flowchart LR
  Core["Core Nodes (:18081/metrics)"] --> Prom["Prometheus / ServiceMonitor (15s)"]
  Rep["Replicant Nodes (:18081/metrics)"] --> Prom
  Prom --> Graf["Grafana (JMQX Cluster Overview, 12 panels)"]
  Prom --> Alert["Alertmanager Rules"]
  Ops["SRE / Console"] -->|"Bearer Token"| Trace["/api/v2/traces (In-Memory Ring Buffer)"]
```

Every metric exported by `BrokerMetricsRegistry` automatically carries two common labels:

- `node` — the value of `jmqx.node.id` (defaults to `node-1` if blank).
- `role` — the node role (`CORE` or `REPLICANT`, defaults to `CORE` if blank).

### Kubernetes ServiceMonitor & Static Scrape Config

The repository ships a ready-to-use `ServiceMonitor` and static `prometheus.yml` snippet at `deploy/monitoring/prometheus-servicemonitor.yaml`:

```yaml title="deploy/monitoring/prometheus-servicemonitor.yaml"
apiVersion: monitoring.coreos.com/v1
kind: ServiceMonitor
metadata:
  name: jmqx
  labels:
    app.kubernetes.io/name: jmqx
spec:
  selector:
    matchLabels:
      app.kubernetes.io/name: jmqx
  endpoints:
    - port: admin
      path: /metrics
      interval: 15s
      scrapeTimeout: 10s
```

For standalone bare-metal deployments:

```yaml title="prometheus.yml"
scrape_configs:
  - job_name: jmqx
    metrics_path: /metrics
    scrape_interval: 15s
    static_configs:
      - targets:
          - 10.0.0.11:18081
          - 10.0.0.12:18081
          - 10.0.0.13:18081
          - 10.0.0.21:18081
```

## 2. Complete Prometheus `/metrics` Reference {#metrics-reference}

`BrokerMetricsRegistry` registers **28** `jmqx_*` gauges (exposed by Micrometer in Prometheus snake_case format) alongside standard JVM and system binders.

### Connections, Sessions, Traffic & Storage

| Metric (Prometheus Name) | Source / Meaning | Alerting / Interpretation |
| --- | --- | --- |
| `jmqx_connections_active` | Active TCP/MQTTS/WS/WSS client connections on this node | Sum across nodes for cluster-wide concurrency. |
| `jmqx_sessions_active` | Active MQTT sessions (connected + persistent disconnected) | Compare with `jmqx_connections_active` to spot offline session buildup. |
| `jmqx_bytes_inbound` | Cumulative inbound bytes read from client sockets | Query with `rate(jmqx_bytes_inbound[1m])`. |
| `jmqx_bytes_outbound` | Cumulative outbound bytes written to client sockets | Query with `rate(jmqx_bytes_outbound[1m])`. |
| `jmqx_storage_rocksdb_write_failures` | Cumulative RocksDB write failures the broker survived | **Critical**: any non-zero increase means acknowledged data may not be persisted. |

### Retained Message Store

| Metric (Prometheus Name) | Source / Meaning | Alerting / Interpretation |
| --- | --- | --- |
| `jmqx_retained_entries` | Current count of stored retained messages | Use `max(...)` in replicated clusters or sum if inspecting per node. |
| `jmqx_retained_bytes` | Total memory/storage bytes held by retained messages | Track headroom against your configured retained capacity cap. |
| `jmqx_retained_evicted` | Cumulative retained entries evicted | Indicates retention pressure or TTL/capacity churn. |
| `jmqx_retained_rejected_too_large` | Cumulative retained publishes rejected for exceeding max payload size | Check publisher payload sizes and limits. |
| `jmqx_retained_rejected_capacity` | Cumulative retained publishes rejected because the store is full | Increase capacity or expire stale retained topics. |

### Security Pipeline (Auth & ACL)

| Metric (Prometheus Name) | Source / Meaning | Alerting / Interpretation |
| --- | --- | --- |
| `jmqx_security_auth_success` | Cumulative successful `CONNECT` authentications | Track login rate via `rate(...[1m])`. |
| `jmqx_security_auth_failure` | Cumulative rejected `CONNECT` authentications (bad credentials) | Spikes often indicate misconfigured devices or credential stuffing. |
| `jmqx_security_auth_error` | Cumulative auth provider runtime errors (timeouts, backend outages) | **Page immediately**: external auth backend (HTTP/DB/JWT) is failing. |
| `jmqx_security_acl_allow` | Cumulative `PUBLISH` ACL allow decisions | Query via `rate(...[1m])` for authorization throughput. |
| `jmqx_security_acl_deny` | Cumulative `PUBLISH` ACL deny decisions | Correlate spikes with topic policy rollouts (see [Authorization](../features/authorization.md)). |

### Cluster State, Rule Engine & Node Drain

| Metric (Prometheus Name) | Source / Meaning | Alerting / Interpretation |
| --- | --- | --- |
| `jmqx_cluster_members_active` | Count of active cluster members reported by `ClusterMembershipRegistry` | Drop below expected `Core + Replicant` count signals node loss or partition. |
| `jmqx_rules_count` | Number of registered SQL rules on this node | Verify consistency across nodes after rule deployments. |
| `jmqx_node_draining` | `1` when graceful drain is active, `0` otherwise | Matches `/readyz` returning `503 DRAINING`. |

### Delivery-Loss Counters

| Metric (Prometheus Name) | Source / Meaning | Alerting / Interpretation |
| --- | --- | --- |
| `jmqx_broker_publish_dropped_not_writable` | QoS 0 messages dropped because a subscriber's socket buffer was full | Indicates slow consumers or undersized write buffers. |
| `jmqx_broker_inflight_abandoned_after_retries` | QoS 1/2 messages abandoned after exhausting retry attempts | **High priority**: reliable delivery exhausted retries for offline/stalled clients. |
| `jmqx_cluster_frames_dropped_slow_peer` | Cluster frames dropped for a peer that stopped draining | Signals cross-node network congestion or a stalled peer JVM. |

### Cross-Node Forwarding Queue

| Metric (Prometheus Name) | Source / Meaning | Alerting / Interpretation |
| --- | --- | --- |
| `jmqx_cluster_forward_dispatched` | Cumulative cross-node publish frames dispatched | Query with `rate(...[1m])` to track port `7900` fan-out. |
| `jmqx_cluster_forward_dropped` | Cumulative cross-node publish frames dropped | Non-zero growth means the async forwarding queue overflowed or timed out. |
| `jmqx_cluster_forward_queue_size` | Current backlog depth in the cross-node forwarding queue | Sustained growth precedes `jmqx_cluster_forward_dropped`. |

### Multi-Raft Snapshot Metrics

| Metric (Prometheus Name) | Source / Meaning | Alerting / Interpretation |
| --- | --- | --- |
| `jmqx_cluster_raft_snapshot_save_success` | Cumulative Raft snapshots successfully persisted | Confirms periodic log compaction is healthy. |
| `jmqx_cluster_raft_snapshot_save_failure` | Cumulative Raft snapshot save failures | **Warning**: investigate disk space, IOPS, or permissions on `data/raft-metadata`. |
| `jmqx_cluster_raft_snapshot_load_success` | Cumulative Raft snapshots successfully loaded | Increments when a recovering Core node catches up via snapshot. |
| `jmqx_cluster_raft_snapshot_entries` | Entry count captured in the most recent snapshot | Tracks metadata state size over time. |

### JVM, Generational ZGC & System Binders

`BrokerMetricsRegistry` also binds five standard Micrometer meter sets:

- `ClassLoaderMetrics` (`jvm_classes_loaded_classes`, etc.)
- `JvmMemoryMetrics` (`jvm_memory_used_bytes{area="heap"}`, `jvm_memory_max_bytes`, etc.)
- `JvmGcMetrics` (`jvm_gc_pause_seconds_max`, `jvm_gc_pause_seconds_count`, `jvm_gc_memory_allocated_bytes_total`) — tracks **Generational ZGC** pauses
- `ProcessorMetrics` (`system_cpu_usage`, `process_cpu_usage`)
- `JvmThreadMetrics` (`jvm_threads_live_threads`, `jvm_threads_states_threads`)

## 3. Pre-Built Grafana Dashboard (12 Panels) {#grafana-dashboard}

Import `deploy/monitoring/grafana-dashboard.json` directly in Grafana (**Dashboards → Import → Upload JSON**). The dashboard uses UID `jmqx-overview`, title **`JMQX Cluster Overview`**, refresh interval `10s`, and default range `now-1h`.

| # | Panel Title | Type | PromQL Query |
| --- | --- | --- | --- |
| 1 | Active Connections | `stat` | `sum(jmqx_connections_active)` |
| 2 | Active Sessions | `stat` | `sum(jmqx_sessions_active)` |
| 3 | Active Cluster Members | `stat` | `max(jmqx_cluster_members_active)` |
| 4 | SQL Rules Count | `stat` | `max(jmqx_rules_count)` |
| 5 | Draining Nodes | `stat` | `sum(jmqx_node_draining)` |
| 6 | Retained Entries | `stat` | `max(jmqx_retained_entries)` |
| 7 | Inbound & Outbound Bytes/s | `timeseries` | `rate(jmqx_bytes_inbound[1m])` / `rate(jmqx_bytes_outbound[1m])` |
| 8 | Retained Storage Bytes & Evicted | `timeseries` | `jmqx_retained_bytes` / `jmqx_retained_evicted` |
| 9 | Auth Rate (success / failure / error) | `timeseries` | `rate(jmqx_security_auth_success[1m])` / `rate(jmqx_security_auth_failure[1m])` / `rate(jmqx_security_auth_error[1m])` |
| 10 | ACL Rate (allow / deny) | `timeseries` | `rate(jmqx_security_acl_allow[1m])` / `rate(jmqx_security_acl_deny[1m])` |
| 11 | JVM Heap Used Bytes | `timeseries` | `sum by (node) (jvm_memory_used_bytes{area="heap"})` |
| 12 | JVM GC Max Pause (seconds) | `timeseries` | `jvm_gc_pause_seconds_max` |

## 4. Production Alertmanager PromQL Rules {#alertmanager-rules}

Load the following baseline rule group into Prometheus and tune thresholds (for example, expected member count `5`) to match your topology:

```yaml title="jmqx-alerts.yaml"
groups:
  - name: jmqx.rules
    rules:
      - alert: JmqxRocksDbWriteFailures
        expr: increase(jmqx_storage_rocksdb_write_failures[5m]) > 0
        for: 0m
        labels:
          severity: critical
        annotations:
          summary: "RocksDB write failures detected on {{ $labels.node }}"
          description: "Acknowledged broker data may not be persisted. Check disk health, space, and permissions immediately."

      - alert: JmqxHighGcPause
        expr: jvm_gc_pause_seconds_max > 0.25
        for: 2m
        labels:
          severity: warning
        annotations:
          summary: "High GC pause on {{ $labels.node }} ({{ $value }}s)"
          description: "Verify -XX:+UseZGC is active and heap headroom is adequate."

      - alert: JmqxAuthErrorSpike
        expr: rate(jmqx_security_auth_error[5m]) > 1
        for: 2m
        labels:
          severity: critical
        annotations:
          summary: "Authentication backend errors spiking on {{ $labels.node }}"
          description: "External auth provider is returning runtime errors (timeouts or 5xx)."

      - alert: JmqxClusterMemberDown
        expr: max(jmqx_cluster_members_active) < 5
        for: 1m
        labels:
          severity: critical
        annotations:
          summary: "Active cluster members below expected quorum/size (current={{ $value }})"
          description: "Check /api/v2/cluster/members and node heartbeat logs."

      - alert: JmqxRetainedEvictionActive
        expr: increase(jmqx_retained_evicted[5m]) > 0 or increase(jmqx_retained_rejected_capacity[5m]) > 0
        for: 2m
        labels:
          severity: warning
        annotations:
          summary: "Retained message eviction or capacity rejection on {{ $labels.node }}"
          description: "Review retained store sizing and topic TTL policies."

      - alert: JmqxInflightAbandoned
        expr: increase(jmqx_broker_inflight_abandoned_after_retries[5m]) > 0
        for: 1m
        labels:
          severity: warning
        annotations:
          summary: "QoS 1/2 inflight messages abandoned on {{ $labels.node }}"
          description: "Reliable deliveries exhausted retries. Inspect slow or persistently offline subscribers."
```

:::tip[Add Transport-Level Alerts]
For large clusters, also consider alerting on `increase(jmqx_cluster_forward_dropped[5m]) > 0`, `increase(jmqx_cluster_frames_dropped_slow_peer[5m]) > 0`, and `increase(jmqx_cluster_raft_snapshot_save_failure[10m]) > 0`.
:::

## 5. Live Log Tracing (`/api/v2/traces`) {#live-tracing}

When debugging a single misbehaving device or topic in production, avoid lowering the global log level. Use the bounded in-memory trace API (each rule defaults to `DEFAULT_MAX_ENTRIES = 2000` entries and previews up to `512` payload bytes; `durationMinutes` defaults to `30` and caps at `10080` minutes / 7 days).

Supported `type` filter dimensions (`TraceFilterType`):

- `clientid` — exact MQTT client identifier (`<clientId>`)
- `topic` — MQTT topic filter (supports `+` and `#` wildcards)
- `ip_address` — client source IP address
- `username` — MQTT username

### Complete Trace Lifecycle Workflow

```bash
export ADMIN_URL="http://127.0.0.1:18081"
export AUTH_HEADER="Authorization: Bearer $TOKEN"

# 1. Create a 15-minute trace for one client
curl -sf -X POST "$ADMIN_URL/api/v2/traces" \
  -H "$AUTH_HEADER" -H 'Content-Type: application/json' \
  -d '{
    "name": "debug-sensor-01",
    "type": "clientid",
    "filter": "sensor-01",
    "durationMinutes": 15,
    "payloadFormat": "text"
  }' | jq

# 2. List active traces or inspect one trace summary
curl -sf "$ADMIN_URL/api/v2/traces" -H "$AUTH_HEADER" | jq
curl -sf "$ADMIN_URL/api/v2/traces/debug-sensor-01" -H "$AUTH_HEADER" | jq

# 3. Query captured entries (supports optional search, event, and limit params)
curl -sf "$ADMIN_URL/api/v2/traces/debug-sensor-01/logs?limit=100&event=all" \
  -H "$AUTH_HEADER" | jq

# 4. Download formatted plain-text trace log JSON payload
curl -sf "$ADMIN_URL/api/v2/traces/debug-sensor-01/download" \
  -H "$AUTH_HEADER" | jq -r '.content' > debug-sensor-01.log

# 5. Stop recording (keeps buffered logs for review)
curl -sf -X POST "$ADMIN_URL/api/v2/traces/debug-sensor-01/stop" \
  -H "$AUTH_HEADER" | jq

# 6. Clear buffered entries (keeps trace rule metadata)
curl -sf -X POST "$ADMIN_URL/api/v2/traces/debug-sensor-01/clear" \
  -H "$AUTH_HEADER" | jq

# 7. Delete the trace rule completely
curl -sf -X DELETE "$ADMIN_URL/api/v2/traces/debug-sensor-01" \
  -H "$AUTH_HEADER" | jq
```

:::info[Interactive Schema & Try-It-Out]
For exact request/response schemas across `/api/v2/traces/*`, `/api/v2/status`, `/api/v2/cluster/members`, `/api/v2/rules`, `/api/v2/retained`, and `/api/v2/node/drain`, visit the **[REST API Explorer](/api)**.
:::

## 6. Verification & Operational Guardrails {#obs-verification}

```bash
# Confirm all 28 jmqx_* metrics are present on a running node
curl -sf http://127.0.0.1:18081/metrics | grep -E '^jmqx_' | cut -d'{' -f1 | sort -u | wc -l

# Confirm node and role labels are attached
curl -sf http://127.0.0.1:18081/metrics | grep '^jmqx_connections_active'
```

- **Remember trace buffers are node-local and in-memory**: If a load balancer routes `<clientId>` to `replicant-2`, start the trace on `replicant-2` (or use the [Admin Console](./admin-console.md) pointed at that node).
- **Avoid broad `#` topic traces under peak load**: The ring buffer safely drops overflow entries without blocking the broker, but broad filters will evict the events you care about almost immediately.
- **Stop and delete finished traces**: Keep active trace counts minimal so `activeTraces` in `/api/v2/status` reflects real ongoing investigations.
