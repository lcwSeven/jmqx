---
sidebar_position: 1
title: "Overview & Architecture"
description: "What JMQX solves, how its Java 25 + Netty 4.2 + embedded RocksDB + Multi-Raft architecture works, the 5-stage message lifecycle, deployment topologies, and core glossary."
---

JMQX is a cloud-native, distributed MQTT 3.1.1 and MQTT 5.0 broker built on **Java 25 LTS**, **Netty 4.2**, **embedded RocksDB**, and **SOFAJRaft Multi-Raft**. It separates cluster state coordination (**Core nodes**) from client connection handling (**Replicant nodes**) so teams can run a single self-contained binary at the edge or scale out to elastic clusters without operating external metadata databases.

## 1. What Problem JMQX Solves & When to Use It {#what-problem}

Many MQTT deployments force a trade-off between lightweight single-node brokers (hard to scale and coordinate) and heavy distributed clusters (complex external dependencies, opaque runtime behavior, high memory footprint per JVM). JMQX addresses that gap for Java and cloud-native engineering teams through four core differentiators:

| Differentiator | Engineering Value | When It Matters Most |
| --- | --- | --- |
| **Java 25 LTS + Netty 4.2 Native Transport** | Automatically selects `io_uring` → `epoll` → `kqueue` → `nio` (`-Djmqx.transport.type=auto\|io_uring\|epoll\|kqueue\|nio`), paired with Generational ZGC (`-XX:+UseZGC`) and Compact Object Headers (`-XX:+UseCompactObjectHeaders`) for predictable tail latency and compact per-connection RSS. | High-concurrency TLS/WebSocket fleets where GC pauses and per-socket overhead dominate latency budgets. |
| **Zero-External-Dependency Embedded RocksDB** | Uses a single unified RocksDB engine (9 column families sharing block cache and write buffer) for retained messages, QoS 1/2 inflight state, persistent sessions, Will messages, rules, and console state. | Edge gateways, air-gapped networks, and fast production rollouts where you do not want to operate a separate Redis/MySQL cluster just to keep broker state durable. |
| **Core / Replicant Multi-Raft Separation** | Core nodes form a fault-tolerant Multi-Raft quorum (`routeShards: 4`, `sessionShards: 4` by default) for cluster metadata, while Replicant nodes terminate client sockets and forward payloads **directly peer-to-peer** over striped Netty TLV connections without bouncing message bodies through Core. | Multi-zone clusters that need independent connection scaling without growing the Raft voting quorum. |
| **Built-In SQL Rules, Tracing, Console & `jmqx-spi`** | Ships an embedded SQL rule engine (republish, webhook, Kafka, JDBC), async bridges (Kafka, RocketMQ, MySQL), Prometheus metrics, a React-based admin console with live dashboard data, and the zero-runtime-dependency `jmqx-spi` extension module (`ServiceLoader`). | Platforms that want filtering, enrichment, observability, and custom lifecycle/sink plugins in one cohesive broker. |

:::tip[When Not to Choose JMQX]
If you need a general-purpose AMQP/enterprise job-queue broker or long-term multi-terabyte event streaming log retention, pair JMQX (for device edge ingress and fan-out) with Kafka or RocketMQ via the built-in rule sinks or message bridges. See [Data Integration](../features/data-integration.md).
:::

## 2. Internal Behavior & 5-Stage Message Lifecycle {#message-lifecycle}

Every MQTT packet traversing JMQX passes through five decoupled stages so slow downstream integrations or cross-node peers never stall client I/O threads:

```mermaid
flowchart LR
  A["1. Connect & Auth (1883/8883/8083/8084)"] --> B["2. Publish, ACL & Rate Limit"]
  B --> C["3. SQL Rule Engine"]
  C --> D["4. Delivery (Local / Peer / Offline)"]
  C --> E["5. Async Sinks & Bridges"]
  D --> F["Subscribers (MQTT 3.1.1 / 5.0)"]
  E --> G["Kafka / RocketMQ / JDBC / Webhook"]
```

1. **Connect & Authenticate**: A client connects over TCP (`1883`), MQTTS (`8883`), WebSocket (`8083`), or WSS (`8084`). JMQX enforces connection rate limits and blacklists, runs the configured auth chain (built-in database, Redis, HTTP, JDBC, file, or `allow_all`), validates the Will topic's `PUBLISH` ACL, and registers the session across the cluster—taking over any duplicate `clientId` safely (sending MQTT 5.0 `DISCONNECT 0x8E`).
2. **Publish, ACL & Rate Limit**: On `PUBLISH`, JMQX resolves MQTT 5.0 Topic Aliases, blocks client writes to `$SYS/` and `$share/`, applies per-`clientId` and per-IP rate limits (`fixed_window`, `sliding_window`, or `token_bucket`), and checks publish ACL permissions before routing.
3. **Evaluate SQL Rules**: Matching rules compiled from `rules.yaml` or the Admin API filter, transform, and project JSON/payload fields concurrently alongside message delivery.
4. **Deliver to Subscribers (Local / Remote / Offline)**: The router always consults the local subscription table first (avoiding missed local deliveries during global route propagation), matches exact, wildcard, and two-level round-robin `$share/{group}/<filter>` subscriptions, forwards cross-node payloads directly to peer nodes over striped `7900` connections, and queues offline QoS 1/2 messages in RocksDB to drain within each client's MQTT 5.0 `Receive Maximum` on reconnect.
5. **Forward to Async Sinks & Bridges**: Triggered rule actions and outbound bridges write through bounded async micro-batch queues to Kafka, RocketMQ, JDBC databases, HTTP webhooks, or custom `jmqx-spi` plugins—isolating broker latency from slow external systems.

### Deployment Topology Matrix

See [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md) for full replication and cross-node forwarding sequence diagrams.

| Topology | Node Composition | Fault Tolerance | Best For |
| --- | --- | --- | --- |
| **Single Node** | `1` Core node (also serves clients) | No quorum HA; durable across restarts via RocksDB | Local dev, CI, edge gateways, small deployments |
| **Small HA Cluster** | `3` Core nodes (also serve clients) | Tolerates `1` Core failure | Production workloads needing HA with moderate connection counts |
| **Large Elastic Cluster** | `3` or `5` Core + `N` Replicant nodes | Tolerates `1` (3-Core) or `2` (5-Core) Core failures; Replicants scale independently | High-scale IoT fleets, heavy fan-out, autoscaling on Kubernetes |

### Core Glossary

| Term | Definition |
| --- | --- |
| `Core Node` | A Raft voting member (`jmqx.cluster.role: core`) that persists authoritative cluster metadata (membership, global routes, session ownership, retained metadata, rules, config) and can also accept MQTT client traffic. |
| `Replicant Node` | A non-voting worker (`jmqx.cluster.role: replicant`) that handles MQTT/WS client connections, holds a read-only replicated route table, and forwards messages peer-to-peer without routing payloads through Core. |
| `Multi-Raft Shard` | An independent SOFAJRaft consensus group partitioning route (`routeShards: 4`) and session (`sessionShards: 4`) metadata across Core nodes to avoid single-group write bottlenecks. |
| `Retained Message` | The last known message with `RETAIN=1` stored per topic in RocksDB (`cf_retained`) and replayed to matching new subscribers according to MQTT 5.0 Retain Handling (`RH`). |
| `Will Message (LWT)` | A Last Will and Testament message registered on `CONNECT`, persisted in RocksDB when `jmqx.will.persist.enabled=true`, and published on abnormal disconnect (or MQTT 5.0 `DISCONNECT 0x04`) after `min(Will Delay, Session Expiry)`. |
| `Shared Subscription` | A `$share/{group}/<filter>` subscription that load-balances matching messages across consumers in the same `{group}` using two-level round-robin (across nodes first, then across local clients on each node). |
| `Rule Sink` | A downstream target bound to a SQL rule (republish, webhook, Kafka, JDBC, or `RuleSinkPlugin` via `jmqx-spi`), executed asynchronously with micro-batching and fault isolation. |
| `Graceful Drain (0x8B)` | The controlled shutdown flow triggered via `POST /api/v2/node/drain` (or Kubernetes `preStop`) that switches `/readyz` to `503 DRAINING`, refuses new `CONNECT` packets, and disconnects existing clients at a bounded rate while sending MQTT 5.0 `DISCONNECT 0x8B` (Server Shutting Down). |

## 3. Complete Runnable Configuration & Quick Start {#quick-start}

Below is a minimal single-node startup using the bundled defaults in `jmqx-app/src/main/resources/config/broker.yaml` and `jmqx-app/src/main/resources/config/cluster.yaml`:

```yaml title="config/broker.yaml (core listener excerpt)"
jmqx:
  broker:
    host: 0.0.0.0
    port: 1883
    bossThreads: 1
    workerThreads: 0
    readerIdleSeconds: 120
    maxQos: 2
    publish:
      noLocalEnabled: false
    session:
      persistentExpirySeconds: 604800
    websocket:
      enabled: true
      host: 0.0.0.0
      port: 8083
      path: /mqtt
```

Launch JMQX with the recommended Java 25 GC flags and verify readiness:

```bash title="Start JMQX single node and verify /readyz"
java -Xms1g -Xmx2g \
  -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  -jar jmqx-app.jar

# Check readiness probe on the default loopback console port
curl -i http://127.0.0.1:18081/readyz
# Expected: HTTP/1.1 200 OK
```

:::note[First-Start Console Password]
When starting with a fresh data directory and the factory password value `public`, JMQX automatically generates a random admin password and prints it once in a `WARN` log entry. To set a fixed initial password on first start only, pass `-Djmqx.admin.auth.password=<secret>`.
:::

## 4. Key Parameters & Observability Metrics {#params-and-metrics}

### Core Configuration Parameters

| Parameter | Default | Description |
| --- | --- | --- |
| `jmqx.broker.port` | `1883` | MQTT TCP listener port (`8883` for MQTTS, `8083` for WS, `8084` for WSS). |
| `jmqx.broker.maxQos` | `2` | Maximum QoS accepted by the broker (`0`, `1`, or `2`). |
| `jmqx.storage.rocksdb.path` | `data/jmqx-rocksdb` | Unified single RocksDB directory (9 column families). |
| `jmqx.storage.durability` | `balanced` | Persistence mode: `strict` (fsync), `balanced` (WAL without fsync), or `memory_first`. |
| `jmqx.cluster.role` | `core` | Node role: `core` or `replicant`. |
| `jmqx.cluster.raft.routeShards` / `sessionShards` | `4` / `4` | Multi-Raft shard counts (`0` selects legacy single-group mode). |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` | Interval for compacted CRC32-verified Raft snapshots (`0` disables periodic snapshots). |
| `jmqx.admin.panel.host` / `port` | `127.0.0.1` / `18081` | Admin Console & REST API bind address (loopback by default for safety). |

### Key Prometheus Metrics (`/metrics`)

| Metric | Type | Meaning |
| --- | --- | --- |
| `jmqx_connections_active` | Gauge | Active client TCP/WS connections on this node. |
| `jmqx_sessions_active` | Gauge | Active tracked sessions (including persistent sessions resident in memory). |
| `jmqx_bytes_inbound` / `jmqx_bytes_outbound` | Gauge | Cumulative inbound and outbound bytes handled by the transport layer. |
| `jmqx_storage_rocksdb_write_failures` | Gauge | Cumulative RocksDB write errors; non-zero indicates durability risk and requires immediate alerting. |
| `jmqx_cluster_members_active` | Gauge | Healthy active cluster members reported by the lease registry. |
| `jmqx_cluster_forward_dropped` | Gauge | Cross-node forwarding frames dropped when the async dispatch queue overflows. |
| `jmqx_node_draining` | Gauge | `1` while the node is gracefully draining, `0` otherwise. |

## 5. Constraints, Operational Gotchas & Where to Go Next {#constraints}

- **Platform Support (glibc only)**: The prebuilt fat JAR (`87 MB`) bundles native RocksDB libraries for **glibc Linux (`amd64` / `arm64`)**, **macOS**, and **Windows**. Alpine (`musl`), `ppc64le`, `s390x`, `riscv64`, and 32-bit architectures are not bundled and must be built from source.
- **Console Bind Security**: Port `18081` binds to `127.0.0.1` by default without TLS. Official Docker images and Kubernetes manifests override this to `0.0.0.0`; before exposing port `18081` beyond localhost or a trusted private network, change the password and enable `jmqx.admin.panel.tls.enabled: true`.
- **Raft Quorum Sizing**: Always deploy an odd number (`1`, `3`, or `5`) of Core nodes. A 2-node Core cluster loses quorum on any single failure and provides worse availability than a single node.
- **Non-Root Container User**: The official container image runs as uid `1000` (`jmqx`). Bind-mounted host volumes must be writable by uid `1000` (`chown -R 1000:1000 <data-dir>`).

### Where to Go Next

| Section | Recommended Reading |
| --- | --- |
| **Protocol Details** | [MQTT 3.1.1 & 5.0 Protocol Support](./protocol-support.md) |
| **Upgrades & Breaking Changes** | [Release History & Upgrade Guide](./release-and-upgrade.md) |
| **Quick Start** | [Download & Install](../quick-start/download.md) · [Connect Clients](../quick-start/connect-clients.mdx) |
| **Cluster Architecture** | [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md) |
| **Features & Extensibility** | [Authentication](../features/authentication.md) · [Authorization](../features/authorization.md) · [SQL Rule Engine](../features/rule-engine.md) · [Data Integration](../features/data-integration.md) · [SPI Plugins](../features/spi-plugins.md) |
| **Deployment & Operations** | [Cluster Deployment](../deployment-and-ops/cluster-deployment.md) · [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md) · [Observability & Console](../deployment-and-ops/observability-and-tracing.md) · [Failure Drills](../deployment-and-ops/failure-drills.md) |
| **Best Practices & API** | [Configuration Reference](../best-practices/configuration-reference.md) · [Benchmarks & Tuning](../best-practices/benchmarks-and-tuning.md) · [REST API (OpenAPI 3.0.3)](/api) |
