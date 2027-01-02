---
sidebar_position: 1
title: "Domain Model Overview"
description: "Explore JMQX's five core domain abstractions—Client & Session, Topic & Subscription, Message & QoS, Retained/Will/Rules, and Core/Replicant Cluster—and how they interact."
---

JMQX is built around five simple, composable building blocks. Together, they turn raw MQTT 3.1/3.1.1/5.0 network packets into reliable message delivery, durable RocksDB storage, SQL rule processing, and multi-node cluster coordination.

Understanding these five roles makes it easy to reason about offline recovery, access control, delivery guarantees, and scaling before diving into detailed feature guides.

## The Five Core Abstractions

| Abstraction | Plain-Language Summary | Key Runtime Components | Deep Dive |
| --- | --- | --- | --- |
| **Client & Session** | A Client is a live connection, while a Session is the account that remembers its subscriptions and unread messages across reconnects. Handles identity, auth fallback, expiry, atomic takeover, and offline backpressure. | `ConnectProcessor`, `BrokerSessionCoordinator`, `SessionState`, `OfflineMessageQueue` | [Client & Session](client-and-session.md) |
| **Topic & Subscription** | A Topic is a folder-like address for messages, and a Subscription is a filter (with optional wildcards) telling JMQX which addresses a session wants. Enforces `$SYS/` & `$share/` isolation, MQTT 5.0 options, and route limits. | `SubscriptionProcessor`, `MqttProtocolSupport`, route trie & shared group manager | [Topic & Subscription](topic-and-subscription.md) |
| **Message & QoS** | A Message carries a payload and metadata, while QoS chooses the delivery guarantee—fast fire-and-forget, at-least-once, or exactly-once. Adds timer-wheel retries, Topic Aliases, expiry, and Request/Response headers. | `PublishAndQosProcessor`, `BrokerInflightManager`, `BrokerTimerWheel`, `TopicAliasTable` | [Message & QoS](message-and-qos.md) |
| **Retained, Will & Rules** | Retained stores the latest value for newcomers, Will announces unexpected disconnects, and Rules filter or forward data using SQL. All durable state shares the unified broker storage engine. | Unified RocksDB (`cf_retained`, `cf_will`), rule engine pipeline, external data bridges | [Retained & Will](../features/retained-and-will.md) · [Rule Engine](../features/rule-engine.md) |
| **Core & Replicant Cluster** | Core nodes form a small consensus brain for metadata, while Replicant nodes scale out to handle device connections and forward messages directly. Separates coordination from high-volume traffic. | Core (`7800`/`17800`), Replicant, `NettyClusterMessageTransport` (`7900`), member leases | [Cluster Topology](cluster-topology.md) |

## End-to-End Relationship Map

The diagram below traces how an MQTT client, its session, subscriptions, messages, server-side automation, and cluster layers connect inside JMQX:

<DocDiagram name="domain-model-map" />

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
