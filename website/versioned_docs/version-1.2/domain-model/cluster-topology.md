---
sidebar_position: 5
title: "Core & Replicant Cluster Topology"
description: "Understand how JMQX separates Multi-Raft state coordination (Core) from horizontally scalable connection nodes (Replicant), including sharded Raft, snapshots, Core-to-Replicant sync, striped port 7900 forwarding, and member leases."
---

JMQX separates **state coordination (Core)** from **device connectivity (Replicant)**. This keeps cluster consensus groups small and reliable while letting edge connection capacity scale horizontally without turning Core nodes into a traffic bottleneck.

## Architecture Diagram

```mermaid
flowchart TB
  subgraph Devices["IoT Devices & Clients"]
    D1["Connected Vehicles / Gateways<br/>(MQTT / MQTTS)"]
    D2["Factory Sensors & Edge<br/>(MQTT / MQTTS)"]
    D3["Web & Mobile Apps<br/>(WS / WSS /mqtt)"]
  end

  LB["L4 Load Balancer<br/>(HAProxy / Nginx / Cloud NLB / K8s Service)<br/>1883 · 8883 · 8083 · 8084"]

  D1 --> LB
  D2 --> LB
  D3 --> LB

  subgraph Replicants["Replicant Layer (Horizontally Scalable Edge Nodes)"]
    R1["Replicant-1<br/>Local Route Replica"]
    R2["Replicant-2<br/>Local Route Replica"]
    RN["Replicant-N<br/>Scale Out / Drain"]
  end

  LB --> R1
  LB --> R2
  LB --> RN

  R1 <-->|"Port 7900: Direct Forwarding (4 stripes/peer)"| R2
  R2 <-->|"Port 7900: Direct Forwarding (4 stripes/peer)"| RN

  subgraph Cores["Core Layer (3 or 5 Nodes · Multi-Raft Quorum)"]
    C1["Core-1 (Leader)<br/>Metadata · Rules · Sessions"]
    C2["Core-2 (Follower)<br/>Replica & Voter"]
    C3["Core-3 (Follower)<br/>Replica & Voter"]
  end

  R1 -.->|"Port 7800: Metadata Sync & Replay"| C1
  R2 -.->|"Port 7800: Metadata Sync & Replay"| C2
  RN -.->|"Port 7800: Metadata Sync & Replay"| C3

  C1 <-->|"Port 17800: Multi-Raft Consensus"| C2
  C2 <-->|"Port 17800: Multi-Raft Consensus"| C3
```

## Core vs Replicant Roles

| Dimension | Core Nodes | Replicant Nodes |
| --- | --- | --- |
| Recommended count | **3** or **5** (fixed odd quorum) | **N** (scale dynamically with traffic) |
| Primary responsibility | Global route table, session uniqueness, SQL rules, blacklists, retained metadata, membership leases | Accept MQTT / MQTTS / WS / WSS connections, maintain read-only route replica, forward messages |
| Fault tolerance | 3 nodes tolerate 1 failure; 5 nodes tolerate 2 failures | Stateless edge failure does not impact quorum; LB shifts devices to healthy peers |
| Recommended durability | `balanced` (or `strict` for zero-loss compliance) | `memory_first` for lowest latency and highest throughput |
| Raft voting | Yes (port `17800`, Multi-Raft shards) | No |

## Cross-Node Message Flow

Suppose **Device A** connects to `Replicant-1` and publishes to `factory/line1/temp`, while **Device B** connects to `Replicant-2` and subscribes to that topic:

```mermaid
sequenceDiagram
  participant A as Device A
  participant R1 as Replicant-1
  participant C as Core Quorum (7800/17800)
  participant R2 as Replicant-2
  participant B as Device B

  B->>R2: SUBSCRIBE factory/line1/temp
  R2->>C: Register route update (port 7800)
  C-->>C: Replicate via Multi-Raft (port 17800)
  C-->>R1: Push route delta (port 7800)
  A->>R1: PUBLISH factory/line1/temp
  Note over R1: Local route lookup (no Core hop!)
  R1->>R2: Direct peer forward (port 7900, striped TCP)
  R2->>B: Deliver message
```

1. **Subscription registration**: Device B subscribes on `Replicant-2`, which updates the Core quorum over port `7800`. Core replicates the change across Raft shards (`17800`) and pushes the route delta to `Replicant-1` and all other peers.
2. **Device publish**: Device A publishes on `Replicant-1` (`1883` / `8883` / `8083` / `8084`).
3. **Local route lookup**: `Replicant-1` checks its local read-only route replica without contacting Core.
4. **Direct peer delivery**: `Replicant-1` forwards the message directly to `Replicant-2` over port `7900` (local subscribers are delivered directly in memory).

## Multi-Raft Sharding & Snapshots (Port `17800`)

Core nodes avoid a single-leader bottleneck by partitioning metadata consensus into independent Multi-Raft shard groups configured under `jmqx.cluster.raft`:

- **Base group**: `groupId: jmqx-metadata`, with Raft election timeout `electionTimeoutMs: 1000`.
- **Sharded state**: `routeShards: 4` partitions topic route updates across 4 Raft groups, and `sessionShards: 4` partitions session ownership/uniqueness across 4 Raft groups. Setting both to `0` falls back to legacy single-group mode.
- **Compacted snapshots**: `snapshotIntervalSecs: 1800` (30 minutes) triggers periodic compacted state-machine snapshots and Raft log truncation so disk usage stays bounded and restarted Core nodes recover quickly. Set to `0` to disable periodic snapshots.

:::note Version default note
The `snapshotIntervalSecs: 1800` default applies to unreleased `master`. In **v1.2.0**, the default was `0` (disabled)—explicitly set `snapshotIntervalSecs: 1800` when upgrading v1.2.0 deployments to bound Raft log growth.
:::

## Core ↔ Replicant Metadata Sync (Port `7800`)

Core nodes expose a full-duplex multiplexed Netty RPC service on port `7800` (`core.bindHost: 0.0.0.0`, `core.port: 7800`). Replicants discover Core nodes via `coreEndpoints` (supports static `host:port` lists and `dns://service:port`).

| Config Key (`jmqx.cluster.*`) | Default | Purpose |
| --- | --- | --- |
| `netty.requestTimeoutMs` | `3000` | Timeout for metadata RPC requests |
| `netty.reconnectBackoffMs` | `1000` | Reconnect delay when a Core link drops |
| `netty.ackBatchSize` | `64` | Number of applied events batched per ACK |
| `netty.ackFlushIntervalMs` | `200` | Max delay before flushing a partial ACK batch |
| `netty.replicantMaxInFlightEvents` | `2048` | Flow-control window of unacked push events per Replicant |
| `netty.replicantPushBatchSize` | `256` | Max events packed into a single push batch |
| `replay.maxEvents` | `200000` | Bounded Core event replay buffer for catching up lagging Replicants |

When a Replicant reconnects after a brief outage and its last seen cursor is still inside `replay.maxEvents`, Core replays only the missed delta events. If the Replicant fell behind the replay window (or is booting cold), Core sends a **full route snapshot** so the edge node restores an exact read-only replica before resuming incremental pushes.

## Peer Forwarding Transport (Port `7900`)

Data-plane `PUBLISH` frames never detour through Core. Nodes exchange forwarded payloads directly over port `7900` using zero-copy direct `ByteBuf` TLV framing in `NettyClusterMessageTransport`:

- **Striped TCP connections**: `message.stripesPerPeer: 4` opens 4 parallel TCP channels per peer pair, eliminating head-of-line blocking under high throughput while preserving per-stripe ordering.
- **Async dispatch queue**: Enabled by default (`dispatch.async.enabled: true`, `queueCapacity: 100000`, `workerCount: 4`, `enqueueTimeoutMs: 2`).
- **Slow-peer protection**: Each stripe caps its pending outbound buffer at **`10,000` frames** (`MAX_PENDING_PER_STRIPE = 10_000`). If a slow or partitioned peer stops draining, excess frames are dropped rather than exhausting sender heap. Every dropped frame increments **`jmqx_cluster_frames_dropped_slow_peer`** (Micrometer: `jmqx.cluster.frames.dropped_slow_peer`).
- **Dynamic endpoint resolution**: `nodeEndpoints` provides static seed mappings (e.g., `node-1=127.0.0.1:7900`), which are automatically updated by membership heartbeats. Set `message.advertiseEndpoint` when running behind NAT or Kubernetes headless services.

## Member Leases & Failure Detection

JMQX tracks live cluster membership with lease-based heartbeats instead of static config files:

| Config Key (`jmqx.cluster.*`) | Default | Effect |
| --- | --- | --- |
| `membership.enabled` | `true` | Enables dynamic node registration & endpoint broadcast |
| `membership.heartbeatIntervalMs` | `5000` | Interval between node heartbeats (`5s`) |
| `membership.leaseTtlMs` | `15000` | Lease expiration without heartbeat (`15s`, i.e., 3 missed heartbeats) |
| `nodeDownCleanupDelayMs` | `15000` | Grace period (`15s`) after node-down detection before removing its global routes |

The `15s` grace window prevents unnecessary route churn during brief GC pauses or transient network blips. If the node does not renew its lease before both timers elapse, Core cleans up the orphaned routes and notifies healthy Replicants.

## Canonical `cluster.yaml` Reference

Key cluster settings from `jmqx-app/src/main/resources/config/cluster.yaml`:

```yaml
jmqx:
  node:
    id: node-1
  cluster:
    role: core
    coreEndpoints: 127.0.0.1:7800
    core:
      bindHost: 0.0.0.0
      port: 7800
    netty:
      requestTimeoutMs: 3000
      reconnectBackoffMs: 1000
      ackBatchSize: 64
      ackFlushIntervalMs: 200
      replicantMaxInFlightEvents: 2048
      replicantPushBatchSize: 256
    nodeDownCleanupDelayMs: 15000
    replay:
      maxEvents: 200000
    membership:
      enabled: true
      heartbeatIntervalMs: 5000
      leaseTtlMs: 15000
    message:
      bindHost: 0.0.0.0
      port: 7900
      stripesPerPeer: 4
      advertiseEndpoint: ""
    nodeEndpoints: node-1=127.0.0.1:7900
    dispatch:
      async:
        enabled: true
        queueCapacity: 100000
        workerCount: 4
        enqueueTimeoutMs: 2
    raft:
      groupId: jmqx-metadata
      routeShards: 4
      sessionShards: 4
      serverId: 127.0.0.1:17800
      initialConf: 127.0.0.1:17800
      dataPath: data/raft-metadata
      electionTimeoutMs: 1000
      snapshotIntervalSecs: 1800
```

## Common Gotchas & Next Steps

- **Open all three internal ports**: Firewalls and Kubernetes NetworkPolicies must allow `7800` (Replicant → Core), `7900` (all nodes mesh), and `17800` (Core ↔ Core). Do not expose these ports to public device traffic.
- **Keep Raft `initialConf` stable**: On Core nodes, `raft.serverId` and `raft.initialConf` must match reachable addresses across the quorum.
- **Monitor slow-peer drops**: Any sustained non-zero rate on `jmqx_cluster_frames_dropped_slow_peer` points to network saturation, GC stalls, or an undersized Replicant on the receiving end.

:::tip Ready to deploy?
Follow the step-by-step [Cluster Deployment & TLS guide](../deployment-and-ops/cluster-deployment.md) for bare-metal startup commands, or [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md) for automated scaling and zero-downtime rolling upgrades.
:::
