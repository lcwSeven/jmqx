---
sidebar_position: 5
title: "Core & Replicant Cluster Topology"
description: "Understand how JMQX separates Multi-Raft state coordination (Core) from horizontally scalable connection nodes (Replicant), including sharded Raft, snapshots, Core-to-Replicant sync, striped port 7900 forwarding, and member leases."
---

JMQX separates **state coordination (Core)** from **device connectivity (Replicant)**. This keeps cluster consensus groups small and reliable while letting edge connection capacity scale horizontally without turning Core nodes into a traffic bottleneck.

## Why Separate Core and Replicant?

Imagine running a busy service organization with a **Command Center + Frontline Counters**:

- **Core nodes are the Command Center**: A small, tightly coordinated team (3 or 5 voting members) keeps the single source of truth—who owns each `clientId`, which topics exist, active SQL rules, blacklists, and node health leases. Because **Raft consensus** requires voting nodes to agree on every change before committing it, keeping this group small (`3` or `5` nodes) makes coordination fast, predictable, and safe. Adding 20 extra voting nodes would only slow down every agreement.
- **Replicant nodes are the Frontline Counters**: They do **not** vote in Raft elections. Instead, they hold a fast local read-only replica of the route table, accept millions of MQTT / MQTTS / WS / WSS connections, and forward messages directly to each other over port `7900`. When traffic doubles, you simply open more frontline counters without slowing down the Command Center.

## Architecture Diagram

<DocDiagram name="cluster-architecture" />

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

<DocDiagram name="cluster-cross-node-flow" />

1. **Subscription registration**: Device B subscribes on `Replicant-2`, which updates the Core quorum over port `7800`. Core replicates the change across Raft shards (`17800`) and pushes the route delta to `Replicant-1` and all other peers.
2. **Device publish**: Device A publishes on `Replicant-1` (`1883` / `8883` / `8083` / `8084`).
3. **Local route lookup**: `Replicant-1` checks its local read-only route replica without contacting Core.
4. **Direct peer delivery**: `Replicant-1` forwards the message directly to `Replicant-2` over port `7900` (local subscribers are delivered directly in memory).

## How High Availability & Automatic Failover Work (Quorum & Leader Election)

Raft guarantees consistency by requiring a strict **majority quorum**—more than half of the voting Core nodes (`floor(N / 2) + 1`)—to acknowledge metadata writes and elect a Leader:

| Core Nodes | Majority Quorum Needed | Node Crashes Tolerated | Production Recommendation |
| --- | --- | --- | --- |
| **1** | `1 / 1` | **0** | Dev / testing only (single point of failure) |
| **2** | `2 / 2` | **0** | **Never use** — losing either node breaks quorum (strictly worse availability than 1 node) |
| **3** | `2 / 3` | **1** | Standard production quorum for most deployments |
| **5** | `3 / 5` | **2** | High-resilience deployments (e.g., rolling upgrades during an unexpected failure) |

<DocDiagram name="cluster-raft-failover" />

### What Happens When a Core Leader Fails?

1. **Detection & election (~1s)**: Followers expect regular Raft heartbeats from the Leader over port `17800`. If the Leader crashes or becomes isolated, once `electionTimeoutMs: 1000` elapses, a healthy Follower starts an election and gathers votes from the remaining majority quorum (`2/3` or `3/5`).
2. **Metadata writes resume automatically**: As soon as the new Leader wins the vote, it accepts new session ownership claims, route updates, and rule changes with zero manual intervention.
3. **Existing MQTT traffic keeps flowing uninterrupted**: Because data-plane `PUBLISH` messages travel directly between Replicants over port **`7900`** using each Replicant's local read-only route replica, **Core Leader election does NOT stall or drop active device-to-device message forwarding**. Only new metadata mutations pause briefly during the ~1s election window.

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

## How Replicants Join, Scale Out & Recover from Network Blips

Because Replicants are non-voting edge workers, you can add or remove them dynamically without changing Raft `initialConf`. Core tracks every node's health with a heartbeat lease and handles temporary disconnects gracefully:

<DocDiagram name="cluster-replicant-sync" />

### Avoiding False-Positive Disconnects

- **Heartbeat (`5s`)**: Every member renews its lease every `membership.heartbeatIntervalMs: 5000`.
- **Lease TTL (`15s`)**: A node is only marked down after `membership.leaseTtlMs: 15000`—meaning **3 consecutive missed heartbeats**.
- **Route cleanup delay (`15s`)**: Even after lease expiration, Core waits an additional `nodeDownCleanupDelayMs: 15000` grace period before removing that node's global routes and notifying peers.

This two-stage cushion ensures brief GC pauses or momentary packet drops never trigger expensive route-table churn or needless reconnect storms.

### Two Recovery Paths After Reconnect

When a Replicant connects (or reconnects) to Core over port `7800`, Core automatically picks the lightest safe sync path:

1. **Short network blip (delta replay)**: If the Replicant's last acknowledged event cursor is still within Core's bounded `replay.maxEvents` (`200,000`) buffer, Core replays **only the missing delta events** and resumes normal incremental pushes.
2. **Cold scale-out or long outage (full snapshot)**: If the Replicant is brand new or fell behind the `200,000`-event replay window, Core transmits a **full route snapshot** so the edge node builds an exact read-only replica before resuming incremental delta pushes.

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
