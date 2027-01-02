---
sidebar_position: 1
title: "Shared Subscriptions"
description: "Distribute MQTT message workloads across consumer groups using $share/{group}/{topicFilter} with two-level round-robin balancing, delivery-plan cluster forwarding, and collision-safe routing keys."
---

Shared subscriptions (`$share/{group}/{topicFilter}`) let multiple MQTT consumers cooperate on the same topic stream. Unlike standard MQTT subscriptions—where every matching client receives a duplicate copy of every message—shared subscriptions **fan out across distinct groups** while **load-balancing within each group**.

## What is a Shared Subscription? {#what-is-shared}

Think of a shared subscription like a **bank teller queue**:

- **Normal subscription (broadcast)**: Every subscriber gets a full copy of every message—useful when a dashboard, logger, and alerting rule each need to see the same event.
- **Shared group (`$share/{group}/{filter}`)**: Multiple workers stand behind the same service queue, and each incoming message is handed to **exactly one** worker in that group—preventing duplicate database writes or double-processed jobs.
- **Multiple shared groups**: Separate teams can each open their own queue on the same topic (for example, `analytics` and `archive`). Every group still receives its own independent copy of each message, while workers inside each group split the workload.

Use `$share/{group}/{filter}` whenever a single backend consumer cannot keep up with publish throughput and you want to scale out horizontally without duplicate processing.

## Core Concepts & Architecture {#architecture}

When a message is published to a topic such as `factory/line1/telemetry`, JMQX delivers it independently to:

- **Every matching normal subscriber**,
- **One member of each matching shared group** (for example, one worker in `analytics` and one worker in `archive`).

Inside a cluster, JMQX uses **two-level round-robin** selection:

1. **Level 1 (Node selection)**: Among all nodes that hold at least one active subscriber for `(group, topicFilter)`, the publishing node rotates through a deterministically sorted node-order snapshot using a per-group `AtomicLong` cursor.
2. **Level 2 (Client selection)**: If the chosen node is the local node, `SharedSubscriptionManager` picks one local subscriber in that group. If the chosen node is remote, the publisher sends a **delivery-plan frame** over port `7900` instructing that peer to pick one of its own local members—never shipping the full subscriber list or duplicating the payload across peers.

<DocDiagram name="shared-subscription" />

This design keeps inter-node traffic strictly bounded to one frame per selected remote node per message, even when a group spans thousands of consumers.

## Protocol Semantics & Edge Cases {#protocol-semantics}

### Subscription Syntax & Validation

The MQTT 5.0 shared subscription filter format is:

```text
$share/{ShareName}/{filter}
```

- `{ShareName}` must be non-empty and must not contain `/`, `+`, or `#`.
- `{filter}` must be a valid MQTT topic filter (exact topic or containing `+` / `#` wildcards).
- **Invalid `$share` filters**: JMQX rejects malformed or unsupported shared subscription filters in `SUBACK` with MQTT 5.0 reason code `0x8F` (Topic Filter Invalid) or `0x9E` (Shared Subscriptions Not Supported), depending on the violation.
- **Subscription-only namespace**: Publishing to any topic starting with `$share/` is forbidden and rejected—even for superuser sessions.

### Collision-Safe Global Routing Key

In cluster metadata, JMQX stores shared subscriptions in `DefaultGlobalSubscriptionRegistry` using a **length-prefixed global key**:

```text
$share/<groupLength>:<group><topicFilter>
```

Prefixing the character length of `{group}` eliminates concatenation ambiguity. For example:

- Group `a` with filter `bc` encodes as `$share/1:abc`
- Group `ab` with filter `c` encodes as `$share/2:abc`

Without the length prefix, both combinations would collapse to the same key and misroute messages across unrelated consumer groups.

### Slow-Consumer Eviction

If a selected member stops draining its outbound socket buffer, JMQX tracks consecutive delivery failures (strikes) for that subscriber. Once strikes reach `jmqx.shared.slowConsumerStrikeThreshold` (default `3`), the slow consumer is evicted from active selection so it cannot stall its group.

### Delivery Guarantees & Re-Selection

- Each node's **Level 1** cursor advances per publish independently of other nodes. Because the ordered node list is cached and rebuilt only when the membership set size or hash changes, the publish hot path avoids sorting or allocating on every message.
- If the local node is selected at Level 1 but has no eligible local subscriber left (for instance, a client disconnected right before dispatch), the selector advances to the next node in the candidate ring automatically.
- For session persistence and QoS handshakes after a member is chosen, see [Message & QoS](../domain-model/message-and-qos.md) and [Client & Session](../domain-model/client-and-session.md).

## Configuration Reference {#configuration}

Configure shared subscription runtime guardrails in `config/shared.yaml` (or override via `-D` JVM flags):

```yaml title="config/shared.yaml"
jmqx:
  shared:
    # Maximum members in one shared group.
    maxSubscribersPerGroup: 1000
    # Slow consumer eviction threshold.
    slowConsumerStrikeThreshold: 3
```

| Parameter | Type | Default | Description |
| --- | --- | --- | --- |
| `jmqx.shared.maxSubscribersPerGroup` | `int` | `1000` | Maximum concurrent clients permitted inside a single shared subscription group on a node. Enforced with a floor of `1`. |
| `jmqx.shared.slowConsumerStrikeThreshold` | `int` | `3` | Consecutive slow/backpressured strikes before a subscriber is evicted from shared delivery. Enforced with a floor of `1`. |

Cross-node forwarding for shared delivery plans reuses the peer transport configured under `jmqx.cluster.message.*` (`port: 7900` by default). See [Cluster Topology](../domain-model/cluster-topology.md) for striped connection and async dispatch settings.

## Verification & Quick Examples {#verification}

Start two subscribers in the same group (`workers`), one subscriber in an independent group (`audit`), and publish four messages:

```bash
# Terminal 1 — group "workers" member 1
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i worker-1 \
  -t '$share/workers/factory/+/temp'

# Terminal 2 — group "workers" member 2
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i worker-2 \
  -t '$share/workers/factory/+/temp'

# Terminal 3 — independent group "audit"
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i audit-1 \
  -t '$share/audit/factory/+/temp'

# Terminal 4 — publish 4 telemetry messages
for i in 1 2 3 4; do
  mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
    -t 'factory/line1/temp' -m "reading-$i"
done
```

Expected distribution:

- `worker-1` and `worker-2` split the 4 messages (`2` each via round-robin).
- `audit-1` receives **all 4** messages because it belongs to a distinct group.

To test malformed filter rejection (`0x8F` / `0x9E`), subscribe to `$share//factory/temp` or `$share/bad/group/factory/temp` and inspect the returned `SUBACK` reason code.

### Key Metrics to Watch

Monitor cluster forwarding and delivery health from the Prometheus scrape endpoint (see [Observability & Console](../deployment-and-ops/observability-and-tracing.md)):

- `jmqx_cluster_forward_dispatched` — forwarded delivery-plan frames dispatched to peers
- `jmqx_cluster_forward_dropped` — forwarded frames dropped under peer backpressure
- `jmqx_cluster_forward_queue_size` — current depth of the cross-node forwarding queue
- `jmqx_cluster_frames_dropped_slow_peer` — frames dropped for a peer that repeatedly failed to drain

## Production Gotchas & Related Docs {#gotchas}

- **Do not assume global strict alternation**: Because each publishing node maintains its own Level 1 cursor, a publisher fleet sending evenly across 3 brokers can temporarily hit the same remote node twice in a row before converging statistically.
- **Avoid tiny groups with high QoS 2 fan-in**: Setting `maxSubscribersPerGroup` too high without bounding consumer throughput increases tail latency if a single slow consumer hits the strike threshold. Pair shared workers with client-side receive maximums and [Rate Limiting & Flow Control](./rate-limiting-and-flow-control.md).
- **Wildcard overlap inside one group**: Keep topic filters consistent across all members of a shared group. Mixing overlapping filters under the same `{group}` complicates capacity planning and strike isolation.
- **No retained replay guarantee per consumer**: Retained messages match normal subscription rules; review [Retained & Will](./retained-and-will.md) before combining `RETAIN=true` with `$share/`.
- **ACL topic checks**: Authorize clients on the **underlying `{topicFilter}`** (not just `$share/...`), and never grant `PUBLISH` on `$share/`.

**Related docs:** [Topic & Subscription](../domain-model/topic-and-subscription.md) · [Cluster Topology](../domain-model/cluster-topology.md) · [Message & QoS](../domain-model/message-and-qos.md) · [Rate Limiting & Flow Control](./rate-limiting-and-flow-control.md) · [Observability & Console](../deployment-and-ops/observability-and-tracing.md)
