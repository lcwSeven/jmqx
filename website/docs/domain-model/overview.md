---
sidebar_position: 1
title: "Domain Model Overview"
description: "Explore JMQX's five core domain abstractions—Client & Session, Topic & Subscription, Message & QoS, Retained/Will/Rules, and Core/Replicant Cluster—and how they interact."
---

JMQX organizes its broker engine around five composable domain abstractions. Together, they bridge wire-level MQTT 3.1/3.1.1/5.0 frames, durable storage in RocksDB, real-time routing, SQL rule processing, and Multi-Raft cluster coordination.

Understanding these boundaries makes it much easier to reason about delivery guarantees, offline recovery, access control, and horizontal scaling before diving into individual feature guides.

## The Five Core Abstractions

| Abstraction | Primary Responsibility | Key Runtime Components | Deep Dive |
| --- | --- | --- | --- |
| **Client & Session** | Connection identity, authentication fallback, session expiry, takeover serialization, and offline backpressure | `ConnectProcessor`, `BrokerSessionCoordinator`, `SessionState`, `OfflineMessageQueue` | [Client & Session](client-and-session.md) |
| **Topic & Subscription** | UTF-8 topic hierarchy, wildcard matching, `$SYS/` & `$share/` isolation, MQTT 5.0 subscription options, and route limits | `SubscriptionProcessor`, `MqttProtocolSupport`, route trie & shared group manager | [Topic & Subscription](topic-and-subscription.md) |
| **Message & QoS** | QoS 0/1/2 delivery handshakes, timer-wheel retries, Topic Aliases, message expiry, and Request/Response metadata | `PublishAndQosProcessor`, `BrokerInflightManager`, `BrokerTimerWheel`, `TopicAliasTable` | [Message & QoS](message-and-qos.md) |
| **Retained, Will & Rules** | Last-known-value storage, unexpected-disconnect announcements, and SQL-based filtering/bridging | Unified RocksDB (`cf_retained`, `cf_will`), rule engine pipeline, external data bridges | [Retained & Will](../features/retained-and-will.md) · [Rule Engine](../features/rule-engine.md) |
| **Core & Replicant Cluster** | Multi-Raft metadata consensus separated from stateless edge connections and striped peer forwarding | Core (`7800`/`17800`), Replicant, `NettyClusterMessageTransport` (`7900`), member leases | [Cluster Topology](cluster-topology.md) |

## End-to-End Relationship Map

The diagram below traces how an MQTT client, its session, subscriptions, messages, server-side automation, and cluster layers connect inside JMQX:

```mermaid
flowchart LR
  subgraph Edge["Edge Access Layer (Replicant / Standalone)"]
    C["Client<br/>(MQTT / MQTTS / WS / WSS)"]
    S["Session<br/>(Expiry · Receive Max · Offline Queue)"]
    T["Topic & Subscription<br/>(Filters · NL / RAP / RH · SubId)"]
    M["Message & QoS<br/>(QoS 0/1/2 · Inflight · Topic Alias)"]
  end

  subgraph State["Broker Services & Durable Engine"]
    RW["Retained & Will<br/>(Last Value · LWT)"]
    RE["SQL Rule Engine<br/>(Filter · Transform · Bridge)"]
    DB["Unified RocksDB<br/>(9 Column Families)"]
  end

  subgraph Cluster["Distributed Coordination"]
    CORE["Core Quorum<br/>(Multi-Raft: 7800 / 17800)"]
    PEER["Peer Forwarding<br/>(Striped TCP: 7900)"]
  end

  C -->|"CONNECT / Auth"| S
  S -->|"SUBSCRIBE / UNSUBSCRIBE"| T
  C -->|"PUBLISH / ACK"| M
  M -->|"Match route table"| T
  M -->|"Persist inflight & offline"| DB
  M -->|"Store retained / trigger LWT"| RW
  RW -->|"Durable state"| DB
  M -->|"Evaluate rules"| RE
  T <-->|"Route sync"| CORE
  S <-->|"Session uniqueness"| CORE
  M <-->|"Cross-node delivery"| PEER
```

## How Data Flows Through the Model

When a device connects and exchanges messages, JMQX keeps the hot path strictly local while isolating consensus to metadata mutations:

1. **Attach identity to a session**: `ConnectProcessor` validates the MQTT version, resolves `clientId` (generating `jmqx-<uuid>` when permitted) and username fallback, checks blacklists and ACLs, and acquires the session slot. Any existing session for the same `clientId` is taken over atomically.
2. **Bind subscriptions to routes**: `SubscriptionProcessor` validates topic filters, enforces `$SYS/` and `$share/` boundaries plus `jmqx.broker.maxSubscriptionsPerClient`, persists MQTT 5.0 options (`NL`, `RAP`, `RH`, `SubId`), and registers the route delta with the Core quorum (in cluster mode).
3. **Deliver messages by QoS contract**: `PublishAndQosProcessor` enforces `maxQos`, resolves `Topic Alias`, checks publish ACLs, triggers retained updates and SQL rules, then fans out to matching local subscribers immediately or forwards across port `7900` to peer nodes.
4. **Absorb slow or offline consumers**: When a persistent session is disconnected or hits its MQTT 5.0 `Receive Maximum` ceiling, QoS 1/2 messages spill into the session's bounded `OfflineMessageQueue` and drain safely on reconnect.
5. **Replicate topology, not payloads**: Core nodes only coordinate low-volume control-plane state (routes, session ownership, rules, blacklists, leases) via Multi-Raft. High-volume PUBLISH frames flow directly between Replicants over striped peer connections.

## Design Principles Behind the Model

- **Protocol Fidelity First**: Standard MQTT 3.1.1 and 5.0 behaviors are preserved by default—for example, broker-wide loopback suppression (`noLocalEnabled`) defaults to `false`, root wildcards never match `$`-prefixed topics, and unknown `PUBREL` packets return `0x92` in MQTT 5.0.
- **Explicit Bounds & Backpressure**: Every unbounded risk has a default ceiling: `OfflineMessageQueue` (`1000` messages/session), `maxSubscriptionsPerClient` (`1000`), `TopicAliasTable` (`64`/connection), `stripesPerPeer` (`4`) with `10,000` pending frames per stripe, and timer-wheel retry limits on inflight packets.
- **Decoupled Control & Data Planes**: Even in a single-node deployment, session state, route matching, inflight tracking, and persistence remain cleanly separated—allowing seamless promotion to a Multi-Raft Core + Replicant cluster.
- **Single-Engine Durability**: Retained messages, QoS 1/2 inflight states, Will messages, and offline queues share a unified RocksDB engine (9 column families sharing block cache and write buffer), tuned via `strict`, `balanced`, or `memory_first` durability modes. See [Persistence & Durability](../features/persistence-and-durability.md).

## Navigation Guide & Next Steps

Choose the domain model document matching your current task:

| If you want to… | Read this page | Related Feature / Ops Guide |
| --- | --- | --- |
| Debug duplicate `clientId` kicks, session expiry, or offline replay | [Client & Session](client-and-session.md) | [Rate Limiting & Flow Control](../features/rate-limiting-and-flow-control.md) |
| Design IoT topic hierarchies, wildcards, `$share/` groups, or `No Local` | [Topic & Subscription](topic-and-subscription.md) | [Shared Subscriptions](../features/shared-subscriptions.md) |
| Understand QoS 1/2 retries, `Topic Alias`, expiry, or Request/Response | [Message & QoS](message-and-qos.md) | [Protocol Support](../introduction/protocol-support.md) |
| Size Core/Replicant nodes, Raft shards, snapshots, or `7800`/`7900`/`17800` ports | [Cluster Topology](cluster-topology.md) | [Cluster Deployment](../deployment-and-ops/cluster-deployment.md) · [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md) |

:::tip New to JMQX?
Start with [Client & Session](client-and-session.md) and [Topic & Subscription](topic-and-subscription.md) to get your client lifecycle and topic taxonomy right before tuning QoS and cluster topology.
:::
