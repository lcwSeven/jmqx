---
sidebar_position: 3
title: "Monitoring, Alerting, REST API v2 & Console"
description: "Includes a built-in Prometheus metrics endpoint, a ready-to-import Grafana dashboard (deploy/monitoring/grafana-dashboard.json), Alertmanager rules, REST API v2, and an embedded Web management console."
---

Includes a built-in Prometheus metrics endpoint, a ready-to-import Grafana dashboard (deploy/monitoring/grafana-dashboard.json), Alertmanager rules, REST API v2, and an embedded Web management console.

## Core Prometheus Metrics (`/metrics`) {#obs-metrics}

| Metric | Description |
| --- | --- |
| `jmqx_connections_active` | Current active TCP / WS connections |
| `jmqx_sessions_active` | Current online sessions |
| `jmqx_bytes_inbound` / `jmqx_bytes_outbound` | Cumulative inbound / outbound bytes (use `rate(...[1m])`) |
| `jmqx_retained_entries` / `bytes` / `evicted` | Retained message count, bytes used, and cumulative evictions |
| `jmqx_security_auth_success` / `failure` / `error` | Connection auth successes, denials, and backend errors |
| `jmqx_security_acl_allow` / `deny` | Publish ACL allows and denials |
| `jmqx_cluster_members_active` | Cluster members with currently valid leases |
| `jmqx_cluster_forward_dispatched` / `jmqx_cluster_forward_dropped` / `jmqx_cluster_forward_queue_size` | Cross-node async forwarding dispatched count, dropped count, and current queue backlog |
| `jmqx_rules_count` | Active SQL rule count |
| `jmqx_node_draining` | `1` when draining, `0` when serving normally |
| `jvm_memory_used_bytes` / `jvm_gc_pause_seconds_max` | JVM heap usage and max ZGC pause duration in seconds |

## Recommended Prometheus Alert Rules (PromQL) {#obs-alerts}

```yaml title="jmqx-alerts.yml"
groups:
  - name: jmqx-broker
    rules:
      - alert: JmqxHighGcPause
        expr: jvm_gc_pause_seconds_max > 0.05
        for: 2m
        labels: { severity: warning }
        annotations:
          summary: "JMQX max ZGC pause exceeded 50ms (node={{ $labels.node }})"

      - alert: JmqxAuthErrorSpike
        expr: rate(jmqx_security_auth_error[2m]) > 5
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX external auth source error rate spiking (node={{ $labels.node }})"

      - alert: JmqxClusterMemberDown
        expr: min(jmqx_cluster_members_active) < 3
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX active cluster members dropped below 3"

      - alert: JmqxRetainedEvicting
        expr: rate(jmqx_retained_evicted[5m]) > 10
        for: 5m
        labels: { severity: warning }
        annotations:
          summary: "JMQX Retained store continuously triggering LRU eviction"
```

## Complete REST API v2 Endpoints (Basic Auth or Bearer Token) {#obs-api}

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/v2/status` | Node ID, role, JDK version, connections/sessions, heap usage, drain state, rule count |
| GET | `/api/v2/cluster/members` | Active cluster member lease list |
| GET | `/api/v2/rules` | All rules with match/sink metrics (`evaluated/matched/failed/delivered/dropped/deadLetter`) |
| POST | `/api/v2/rules` | Validate SQL, create/update rule, replicate across the cluster, and persist |
| DELETE | `/api/v2/rules/{id}` | Delete rule and release its sink resources (cluster-wide sync) |
| GET | `/api/v2/node/drain` | Query drain progress and remaining session count |
| POST | `/api/v2/node/drain` | Start graceful draining at the specified rate |
| GET | `/api/v2/traces` | List all active and completed log trace rules |
| POST | `/api/v2/traces` | Create a trace rule (`type`: `clientid` / `topic` / `ip`, `durationMinutes`, `payloadFormat`) |
| GET | `/api/v2/traces/{name}` | Get summary status for a trace rule |
| GET | `/api/v2/traces/{name}/logs` | Query captured trace events (supports `search`, `event`, `limit`) |
| POST | `/api/v2/traces/{name}/stop` | Stop an active trace rule |
| POST | `/api/v2/traces/{name}/clear` | Clear buffered logs for a trace rule |
| DELETE | `/api/v2/traces/{name}` | Delete a trace rule and its buffered events |

```json title="GET /api/v2/status Response Example"
{
  "nodeId": "core-0",
  "nodeRole": "CORE",
  "nodeIp": "10.244.0.12",
  "javaVersion": "25.0.1",
  "activeConnections": 12450,
  "activeSessions": 12450,
  "draining": false,
  "heapUsedBytes": 512000000,
  "heapMaxBytes": 2147483648,
  "ruleCount": 3,
  "activeTraces": 1
}
```

## Real-Time Log Tracing (`/api/v2/traces`) {#obs-trace}

Debug misbehaving devices or topic routing without raising global log levels. Trace rules match by `clientid`, `topic`, or `ip` for a bounded duration (default 30 minutes, max 7 days) and capture payloads as `text` or `hex`:

```bash title="Create & query a trace rule"
# 1. Start tracing a specific client for 15 minutes
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces \
  -H 'Content-Type: application/json' \
  -d '{"name":"debug-dev-01","type":"clientid","filter":"dev-01","durationMinutes":15,"payloadFormat":"text"}'

# 2. Fetch recent matching events
curl -u admin:"$ADMIN_PASSWORD" "http://127.0.0.1:18081/api/v2/traces/debug-dev-01/logs?limit=100"

# 3. Stop and remove when done
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces/debug-dev-01/stop
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/traces/debug-dev-01
```

## Embedded Web Admin Console (`/admin/`) {#obs-console}

Explore every endpoint interactively in the [REST API Explorer](/api), or download the raw OpenAPI 3.0.3 contract from [docs/openapi.yaml ↗](https://github.com/lcwSeven/jmqx/blob/master/docs/openapi.yaml).

Open `http://<node>:18081/admin/`. Beyond cluster overview, clients, blacklist, Auth/ACL, built-in users, and bridges, the console provides three dedicated operations pages:

- **SQL Rule Engine**: Visually manage all rules, monitor live `eval / match / fail` and per-sink `delivered / dropped / dlq` metrics, and configure `republish / webhook / kafka / jdbc / log` (and custom SPI) sinks via dynamic forms.
- **Log Tracing**: Create temporary traces by Client ID, Topic, or IP, filter captured MQTT events in real time, and clear or delete trace rules.
- **Node Ops**: Displays live node status cards, the active cluster member lease table, and a graceful drain control panel with a confirmation modal.
