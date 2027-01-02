---
sidebar_position: 1
title: "Overview & Architecture"
description: "What JMQX is, why teams choose it, how a message flows in 5 simple steps, core MQTT concepts explained with everyday analogies, and how to start in 30 seconds."
---

## What is JMQX?

JMQX is an open-source **MQTT messaging hub** built in Java for real-time IoT and connected-device systems. It acts like a reliable postal sorting center between your **sensors, smart devices, vehicles, mobile/web apps, and backend services**—receiving updates over standard MQTT 3.1.1 and MQTT 5.0 and instantly delivering them to whoever needs them.

You can run JMQX as a single self-contained app on an edge server or laptop, then grow into a fault-tolerant multi-node cluster as your fleet expands—without setting up an external database or cache first.

<DocDiagram name="overview-big-picture" />

## Why Choose JMQX? {#what-problem}

Many teams have to pick between simple single-server brokers that are hard to scale and complex distributed systems that require extra databases and steep operational overhead. JMQX keeps things simple from day one while staying ready for production:

| Benefit | What It Means for Your Team |
| --- | --- |
| **Pure Java, Easy to Own** | Built on modern Java, so Java and backend teams can run, debug, profile, and extend it with familiar tools and workflows instead of treating it as a black box. |
| **Zero External Database Required** | Everything—saved device states, offline messages, rules, and console settings—is stored inside JMQX itself. Start with one container or one JAR file, even in offline or edge networks. |
| **Smooth Scaling: Edge to Cluster** | Begin with a single node for development or a small site. Move to a 3-node high-availability cluster for failover, and add scalable worker nodes whenever device connections grow. |
| **Built-In Console, Tracing & Rules** | Includes a visual web dashboard, live per-device message tracing, SQL-based data routing (to webhooks, Kafka, RocketMQ, and databases), Prometheus metrics, and a clean Java plugin API. |

:::tip[When Not to Choose JMQX]
JMQX focuses on real-time device messaging and routing. If you need a general-purpose enterprise job queue (AMQP) or long-term storage for multi-terabyte event logs, keep JMQX at the device edge and forward events to **Kafka** or **RocketMQ** using built-in rules or bridges. See [Data Integration](../features/data-integration.md).
:::

## How a Message Flows (5 Simple Steps) {#message-lifecycle}

When a device sends data to JMQX, the message moves through five independent steps so slow external systems never hold up live devices:

<DocDiagram name="message-lifecycle" />

1. **Connect & Verify** — A device or app connects over MQTT TCP (`1883`), TLS (`8883`), WebSocket (`8083`), or secure WebSocket (`8084`). JMQX verifies its identity using your chosen login method (built-in accounts, database, Redis, HTTP service, file, or open mode for testing) and safely replaces any stale connection with the same device ID.
2. **Safety Check** — Before routing a message, JMQX checks traffic rate limits, blocks unauthorized writes to internal system channels, and confirms the device has permission to publish to that topic.
3. **Rule Engine** — Any SQL rules you have enabled inspect, filter, and reshape the message in real time (for example, triggering an alert only when `temperature > 80`).
4. **Smart Delivery** — JMQX delivers the message to matching subscribers right away—whether they are connected to the same server, connected to another server in the cluster, or temporarily offline (queued safely until they reconnect).
5. **Forward to Business Systems** — Matching rule actions and data bridges asynchronously send data out to Kafka, RocketMQ, databases, HTTP webhooks, or your own Java plugins.

Want the deeper engineering breakdown of routing, storage, and cluster forwarding? Start with the [Domain Model Overview](../domain-model/overview.md) and [Cluster Topology](../domain-model/cluster-topology.md).

## Core Concepts at a Glance {#core-concepts}

If you are new to MQTT or JMQX, these eight concepts cover everything you need to design your first system:

| Concept | Everyday Analogy | What It Does | Deep Dive |
| --- | --- | --- | --- |
| **Publish / Subscribe (Pub/Sub)** | Radio channel or newspaper subscription | Senders publish updates without knowing who is listening; listeners subscribe to only the updates they care about. | [Topic & Subscription](../domain-model/topic-and-subscription.md) |
| **Topic** | Folder path (`factory/line-1/temp`) | A slash-separated address used to organize messages and filter them with wildcards (`+` for one level, `#` for many levels). | [Topic & Subscription](../domain-model/topic-and-subscription.md) |
| **QoS 0 / 1 / 2** | Regular mail / registered mail / signed receipt | Delivery guarantee levels: **0** (send once, fastest), **1** (at least once), and **2** (exactly once, for critical updates). | [Message & QoS](../domain-model/message-and-qos.md) |
| **Session** | Chat account remembering unread messages | Keeps track of a device's subscriptions and stores unread QoS 1/2 messages while the device is offline, then delivers them when it reconnects. | [Client & Session](../domain-model/client-and-session.md) |
| **Retained Message** | Bulletin board pinned post | The latest saved status on a topic; any new subscriber immediately receives it the moment it subscribes. | [Message & QoS](../domain-model/message-and-qos.md) |
| **Will Message (LWT)** | Emergency note left at check-in | A message registered on connect that JMQX automatically broadcasts if a device disconnects unexpectedly (for example, power loss). | [Client & Session](../domain-model/client-and-session.md) |
| **Shared Subscription** | Bank teller queue | Spreads incoming messages across a group of backend workers so each message is processed once instead of duplicated everywhere. | [Topic & Subscription](../domain-model/topic-and-subscription.md) |
| **Core & Replicant Nodes** | Command center + frontline counters | **Core** nodes manage cluster state and failover in an odd-sized group; **Replicant** nodes handle growing numbers of device connections without adding voting overhead. | [Cluster Topology](../domain-model/cluster-topology.md) |

## Deployment Scale Path & 30-Second Start {#quick-start}

Start small and scale only when your availability or connection requirements grow:

| Stage | Setup | Fault Tolerance | Best For |
| --- | --- | --- | --- |
| **Single Node** | `1` Core node (also handles clients) | Data persists across restarts | Local dev, CI, edge gateways, small sites |
| **3-Node HA** | `3` Core nodes (also handle clients) | Survives `1` node failure | Production apps needing high availability |
| **Elastic Cluster** | `3` or `5` Core + `N` Replicant nodes | Survives `1` (3-Core) or `2` (5-Core) Core failures; Replicants scale independently | Large IoT fleets, high fan-out, Kubernetes autoscaling |

### Start with Docker

```bash title="Launch a single JMQX node with Docker"
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0

# View the auto-generated admin password printed on first start
docker logs jmqx | grep -i password
```

### Start with the Fat JAR (JDK 25)

```bash title="Run the standalone JAR and check readiness"
java -jar jmqx-app.jar

# Confirm the broker is ready
curl -i http://127.0.0.1:18081/readyz
```

Open **`http://127.0.0.1:18081/admin/`** to access the built-in Admin Console. For production JVM flags, Docker Compose stacks, and Helm installation, see [Installation & Startup](../quick-start/installation.mdx).

:::note[First-Start Console Password & Defaults]
- On first startup with a fresh data directory, JMQX replaces the factory default password (`public`) with a random password and prints it **once** in a `WARN` log line. To choose your own initial password on first boot, pass `-Djmqx.admin.auth.password=<secret>`.
- Default listener ports: MQTT TCP `1883`, MQTTS `8883` (TLS, off by default), WebSocket `8083` (`/mqtt`), WSS `8084` (TLS, off by default), and Admin Console / REST API `18081` (binds `127.0.0.1` by default outside Docker; Docker binds `0.0.0.0`).
- Prebuilt JARs support glibc Linux (`amd64` / `arm64`), macOS, and Windows; Docker containers run as non-root uid `1000`.
:::

## Next Steps {#constraints}

| Area | Recommended Reading |
| --- | --- |
| **Protocol Support** | [MQTT 3.1.1 & 5.0 Protocol Support](./protocol-support.md) · [Release History & Upgrade Guide](./release-and-upgrade.md) |
| **Quick Start** | [Download](../quick-start/download.md) · [Installation & Startup](../quick-start/installation.mdx) · [Connecting Clients](../quick-start/connect-clients.mdx) · [End-to-End Tutorial](../quick-start/end-to-end-tutorial.mdx) |
| **Domain Model** | [Domain Model Overview](../domain-model/overview.md) · [Client & Session](../domain-model/client-and-session.md) · [Topic & Subscription](../domain-model/topic-and-subscription.md) · [Message & QoS](../domain-model/message-and-qos.md) |
| **Cluster Topology** | [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md) |
| **Features** | [Authentication](../features/authentication.md) · [Authorization (ACL)](../features/authorization.md) · [SQL Rule Engine](../features/rule-engine.md) · [Data Integration](../features/data-integration.md) · [SPI Plugins](../features/spi-plugins.md) |
| **Operations** | [Cluster Deployment](../deployment-and-ops/cluster-deployment.md) · [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md) · [Observability & Console](../deployment-and-ops/observability-and-tracing.md) · [Failure Drills](../deployment-and-ops/failure-drills.md) |
| **Reference & API** | [Configuration Reference](../best-practices/configuration-reference.md) · [Benchmarks & Tuning](../best-practices/benchmarks-and-tuning.md) · [REST API (OpenAPI 3.0.3)](/api) |
