---
sidebar_position: 3
title: "Core & Replicant Cluster Topology"
description: "Understand how JMQX separates Multi-Raft state coordination (Core) from horizontally scalable connection nodes (Replicant) with direct peer-to-peer message forwarding."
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

  R1 <-->|"Port 7900: Direct Forwarding"| R2
  R2 <-->|"Port 7900: Direct Forwarding"| RN

  subgraph Cores["Core Layer (3 or 5 Nodes · Multi-Raft Quorum)"]
    C1["Core-1 (Leader)<br/>Metadata · Rules · Sessions"]
    C2["Core-2 (Follower)<br/>Replica & Voter"]
    C3["Core-3 (Follower)<br/>Replica & Voter"]
  end

  R1 -.->|"Port 7800: Metadata Sync"| C1
  R2 -.->|"Port 7800: Metadata Sync"| C2
  RN -.->|"Port 7800: Metadata Sync"| C3

  C1 <-->|"Port 17800: Raft Consensus"| C2
  C2 <-->|"Port 17800: Raft Consensus"| C3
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
  R1->>R2: Direct peer forward (port 7900)
  R2->>B: Deliver message
```

1. **Subscription registration**: Device B subscribes on `Replicant-2`, which updates the Core quorum over port `7800`. Core replicates the change across Raft shards (`17800`) and pushes the route delta to `Replicant-1` and all other peers.
2. **Device publish**: Device A publishes on `Replicant-1` (`1883` / `8883` / `8083` / `8084`).
3. **Local route lookup**: `Replicant-1` checks its local read-only route replica without contacting Core.
4. **Direct peer delivery**: `Replicant-1` forwards the message directly to `Replicant-2` over port `7900` (local subscribers are delivered directly in memory).

:::tip Ready to deploy?
Follow the step-by-step [Cluster Deployment & TLS guide](../deployment-and-ops/cluster-deployment.md) for bare-metal startup commands, or [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md) for automated scaling and zero-downtime rolling upgrades.
:::
