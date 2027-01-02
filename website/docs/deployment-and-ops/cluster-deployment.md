---
sidebar_position: 1
title: "Multi-Node Cluster Deployment & TLS Configuration"
description: "Understand how Core and Replicant nodes work together with a visual architecture diagram, then follow the port matrix, launch templates, and TLS guide for a 3 Core + N Replicant cluster."
---

Understand how Core and Replicant nodes work together with a visual architecture diagram, then follow the port matrix, launch templates, and TLS guide for a 3 Core + N Replicant cluster.

## Cluster Architecture & How It Works (Core + Replicant) {#dep-architecture}

JMQX separates cluster coordination from client traffic: **Core nodes** act as the reliable brain managing shared state, while **Replicant nodes** handle device connections and live message delivery. Each layer scales independently without turning the core quorum into a traffic bottleneck.

For the full Mermaid architecture diagram, role comparison table, and sequence diagram, see [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md).

  

## How Cross-Node Messaging Works {#dep-message-flow}

Suppose **Device A** connects to `Replicant-1` and publishes to `factory/line1/temp`, while **Device B** connects to `Replicant-2` and subscribes to that topic. Delivery takes four simple steps:

1. **Subscribe & Sync**: Device B subscribes on `Replicant-2` → `Replicant-2` notifies `Core` on port `7800` → `Core` replicates the update across the quorum (`17800`) and pushes it to `Replicant-1` and other nodes (`7800`).
2. **Publish**: Device A sends the message to `Replicant-1` over port `1883 / 8883`.
3. **Local Route Lookup**: `Replicant-1` checks its local routing copy (no round-trip to Core) and sees a subscriber on `Replicant-2`.
4. **Direct Delivery**: `Replicant-1` forwards the message **directly** to `Replicant-2` via port `7900`, and `Replicant-2` delivers it to Device B. (Subscribers on the same node receive it immediately in memory.)

:::note[Why Core + Replicant Scales So Cleanly]
Growing from 2 to 20 Replicant nodes keeps the Core quorum at just 3 nodes—consensus overhead does not grow with your message rate. A Replicant failure or rolling restart never threatens cluster quorum; once removed from the load balancer, clients simply reconnect to healthy workers.
:::

## Complete Port Matrix (8 Ports) {#dep-ports}

| Port | Config Key | Purpose | Security Zone |
| --- | --- | --- | --- |
| `1883` | `jmqx.broker.port` | MQTT over TCP | Public / LB |
| `8883` | `jmqx.broker.mqtts.port` | MQTTS (TLS) | Public / LB |
| `8083` | `jmqx.broker.websocket.port` | MQTT over WS (path `/mqtt`) | Public / LB |
| `8084` | `jmqx.broker.wss.port` | MQTT over WSS (TLS) | Public / LB |
| `7800` | `jmqx.cluster.core.port` | Cluster state replication | Cluster internal only |
| `7900` | `jmqx.cluster.message.port` | Inter-node messaging | Cluster internal only |
| `17800` | `jmqx.cluster.raft.serverId` | Cluster consensus & leader election | Core internal only |
| `18081` | `jmqx.admin.panel.port` | Console, API v2, probes, `/metrics` | Internal / Monitoring |

## 3 Core + N Replicant Bare-Metal / VM Launch Example {#dep-cluster}

Assuming three Core IPs `10.0.0.11 / 10.0.0.12 / 10.0.0.13` and one Replicant IP `10.0.0.21`:

```bash title="Core Node 1 (core-1 @ 10.0.0.11)"
java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=core-1 \
  -Djmqx.cluster.role=core \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.raft.routeShards=4 \
  -Djmqx.cluster.raft.sessionShards=4 \
  -Djmqx.cluster.raft.serverId=10.0.0.11:17800 \
  -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 \
  -Djmqx.storage.durability=balanced \
  -jar jmqx-app/target/jmqx-app.jar
```

```bash title="Replicant Node (replicant-1 @ 10.0.0.21)"
java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=replicant-1 \
  -Djmqx.cluster.role=replicant \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.21:7900 \
  -Djmqx.storage.durability=memory_first \
  -jar jmqx-app/target/jmqx-app.jar
```

:::warning[Critical Note]
`jmqx.cluster.raft.serverId` must be a real IP or FQDN routable by the other Core nodes - **never** use `0.0.0.0`. Setting both `routeShards` and `sessionShards` to `0` falls back to a single unsharded consensus group; keep the default of `4` state partitions in production to spread write load.
:::

## Enabling MQTTS (8883) & WSS (8884) TLS {#dep-tls}

MQTTS and WSS share the same PEM certificate configuration. Ensure the private key file is readable only by the OS user running JMQX:

```ini title="config/broker.yaml"
jmqx:
  broker:
    mqtts:
      enabled: true
      port: 8883
    wss:
      enabled: true
      port: 8884
      path: /mqtt
    tls:
      certChainFile: /etc/jmqx/certs/fullchain.pem
      privateKeyFile: /etc/jmqx/certs/privkey.pem
      privateKeyPassword: ""
```
