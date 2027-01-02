---
sidebar_position: 1
title: "Core Concepts & System Architecture"
description: "JMQX uses a distributed architecture that separates cluster state coordination (Core nodes) from client connection handling (Replicant nodes), with built-in local persistence and an SQL rule engine."
---

JMQX uses a distributed architecture that separates cluster state coordination (Core nodes) from client connection handling (Replicant nodes), with built-in local persistence and an SQL rule engine.

## Architecture Overview & Design Principles {#arch-adr}

Designed for IoT developers, architects, and operations teams, JMQX prioritizes straightforward deployment, predictable low-latency messaging, and elastic horizontal scaling:

| Design Principle | What It Means for You |
| --- | --- |
| **Separated Control & Access Planes** | Cluster coordination is decoupled from device connections, so you can scale client capacity independently without enlarging the core quorum. |
| **Built-In Local Persistence** | Offline messages, persistent sessions, retained messages, Last Will messages, and rules are stored on disk automatically—no external database is needed to survive restarts. |
| **High Concurrency & Low Latency** | Unified support for MQTT 3.1.1, MQTT 5.0, and WebSocket delivers smooth, consistent latency under heavy concurrent subscriptions and bursts. |
| **Native SQL Rules & Data Bridging** | Filter, transform, and route device payloads with SQL directly to Kafka, relational databases, webhooks, or other MQTT topics. |

## Node Roles: Core vs. Replicant {#arch-roles}

See the visual Mermaid architecture and cross-node sequence diagrams in [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md).

### Core Nodes (Cluster State & Coordination)

- Maintain authoritative cluster state, including configuration, rules, blacklist, membership, global subscriptions, retained messages, and cluster-wide session uniqueness (connecting with an existing Client ID automatically takes over the previous session).
- In production, deploy **3 or 5 Core nodes** to form a fault-tolerant quorum that keeps coordinating even if a node goes offline.
- Stream routing updates to all Replicant nodes so every worker stays synchronized for efficient delivery.

### Replicant Nodes (Scalable Client Connection Workers)

- Terminate MQTT, MQTTS, WebSocket, and WSS connections from devices and apps while holding a read-only local copy of global routing state.
- When a message targets a subscriber on another node, Replicants forward it **directly to the peer node**—**without routing payload traffic through Core nodes**.
- Stay lightweight to add or remove, letting you scale out during traffic peaks and scale back down cleanly.

| Topology | Node Composition | When to Use |
| --- | --- | --- |
| **Single Node** | 1 Core node (also accepts clients) | Local development, testing, edge gateways, or small deployments |
| **Small HA Cluster** | 3 Core nodes (also accept clients) | Production workloads needing high availability with moderate connection counts |
| **Large Elastic Cluster** | 3 or 5 Core + N Replicant nodes | High-scale IoT fleets, heavy message fan-out, and independent horizontal scaling |

## End-to-End Message Flow {#arch-hotpath}

From device connection to external system integration, every message flows through five clear stages:

1. **Connect & Authenticate**: A client connects over TCP, TLS, WebSocket, or WSS. JMQX checks the blacklist and connection rate limits, verifies credentials against the configured auth chain (built-in database, Redis, HTTP, etc.), and registers the session across the cluster (taking over any duplicate Client ID).
2. **Publish & Authorize**: The client publishes a message (resolving MQTT 5.0 Topic Alias if used). JMQX applies per-client and per-IP rate limits and verifies publish ACL permissions before accepting the payload.
3. **Evaluate SQL Rules**: Matching SQL rules filter, enrich, or transform the payload concurrently alongside message delivery, keeping client throughput responsive.
4. **Deliver to Subscribers**: JMQX matches exact, wildcard, and shared (`$share`) subscriptions, delivers directly to local sessions, and forwards cross-node messages straight to peer nodes holding remote subscribers. For offline persistent sessions, messages are queued according to QoS and message expiry and drained within MQTT 5.0 `Receive Maximum` flow-control limits upon reconnect.
5. **Forward to External Systems**: Triggered rule actions are batched and sent asynchronously to Kafka, JDBC databases, HTTP webhooks, or republished MQTT topics—isolating slow or unavailable downstream systems from broker messaging latency.

## Horizontal Scaling, Fault Tolerance & Upgrades {#arch-modules}

### Horizontal Scaling

When connection counts, TLS handshakes, or fan-out volume grow, add more **Replicant** nodes behind your Layer-4 TCP/WebSocket load balancer (or let Kubernetes HPA scale them automatically). Each new node discovers the cluster, syncs routing state, and starts serving clients once `/readyz` turns green.

### Handling Node Failures

- **Replicant failure**: Core nodes and healthy Replicants keep running normally. Once the load balancer removes the failed worker, devices reconnect to healthy nodes and persistent sessions resume smoothly.
- **Core failure**: A 3-node Core group tolerates 1 failure and a 5-node group tolerates 2 failures. Surviving nodes automatically elect a new leader to preserve consistency for configuration, rules, and sessions.
- **Downstream integration failure**: Asynchronous batching and isolation buffer transient slowdowns or outages in Kafka, databases, or webhooks without disrupting MQTT traffic.

### Rolling Upgrades

Before upgrading or restarting a node, trigger **graceful draining** from the **Node Operations** page in the admin console or via REST API. The node marks `/readyz` unready so load balancers stop sending new connections, then disconnects existing clients at a controlled rate to avoid reconnect storms and enable smooth, zero-downtime upgrades.
