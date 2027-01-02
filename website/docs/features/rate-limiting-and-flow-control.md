---
sidebar_position: 6
title: "Rate Limiting & Flow Control"
description: "Protect JMQX and downstream clients with multi-layer defense-in-depth: CONNECT and PUBLISH throttling, MQTT 5 Receive Maximum pacing, Netty slow-consumer backpressure, and shared-subscription strike eviction."
---

Traffic spikes, buggy firmware reconnect loops, and slow consumers can exhaust sockets, memory, and CPU if left unchecked. JMQX applies five layered defenses from the TCP handshake down to outbound delivery queues so a misbehaving client cannot starve healthy workloads.

## Defense-in-Depth Architecture {#flow-control-layers}

Incoming connections and messages pass through admission controls, while outbound queues push back independently on slow receivers:

```mermaid
flowchart TD
    A["Client CONNECT / PUBLISH"] --> B["Layer 1: CONNECT Throttle (globalPerSecond / ipPerSecond)"]
    B -->|"Rejected"| R1["Disconnect + Warning Log"]
    B -->|"Accepted"| C["Layer 2: PUBLISH Throttle (clientId / ip)"]
    C -->|"Throttled"| R2["Drop / Reject + Warning Log"]
    C -->|"Allowed"| D["Layer 3: MQTT 5 Receive Maximum Pacing"]
    D -->|"Inflight Window Full"| Q1["Defer in Session Queue until PUBACK / PUBCOMP"]
    D -->|"Slot Available"| E["Layer 4: Netty High-Water-Mark Backpressure"]
    E -->|"Channel Not Writable (QoS 0)"| R3["Drop + Increment jmqx_broker_publish_dropped_not_writable"]
    E -->|"Channel Not Writable (QoS 1/2)"| Q2["Buffer in Session Queue; Drain on onWritabilityChanged"]
    E -->|"Writable"| F["Deliver to Subscriber"]
    Q2 -->|"Repeated Strikes >= 3"| G["Layer 5: Shared Subscription Strike Eviction"]
```

| Layer | Trigger Scope | Primary Protection Goal | Configuration Location |
| --- | --- | --- | --- |
| **1. CONNECT throttle** | Global & per source IP | Absorb mass restart/reconnect storms before auth and session allocation | `jmqx.broker.rateLimit.connect.*` |
| **2. PUBLISH throttle** | Per `clientId` & per source IP | Cap noisy publishers and prevent single-tenant saturation | `jmqx.broker.rateLimit.{clientId,ip,publish}.*` |
| **3. MQTT 5 `Receive Maximum`** | Per session (outbound QoS 1/2) | Bound concurrent unacknowledged inflight packets per subscriber | Negotiated on MQTT 5 `CONNECT` |
| **4. Netty backpressure** | Per channel writability | Prevent direct/heap buffer OOM when a TCP receiver stalls | Automatic (QoS 0 drop, QoS 1/2 queue) |
| **5. Shared-sub strike eviction** | Per shared subscription member | Evict chronically slow workers so healthy peers keep draining | `jmqx.shared.slowConsumerStrikeThreshold` |

:::note[Interaction with Authentication & QoS Semantics]
CONNECT throttling runs before expensive database or HTTP authentication calls, protecting your auth backends during outage recovery. For details on session queues and QoS 0/1/2 delivery guarantees, see [Message Delivery & QoS Semantics](../domain-model/message-and-qos.md).
:::

## Rate Limiting Algorithms {#rate-limit-algorithms}

Both `jmqx.broker.rateLimit.publish.strategy` and `jmqx.broker.rateLimit.connect.strategy` support three per-key algorithms implemented in `BrokerRateLimiter`:

| Strategy | Implementation Mechanics | Burst Handling | Memory per Active Key | Best Fit |
| --- | --- | --- | --- | --- |
| `fixed_window` *(default)* | Tracks a single counter per integer second (`nowMs / 1000`). Resets on each second boundary. | Allows up to `2×` limit across a second boundary | Lowest (one counter + timestamp) | High-cardinality fleets with tight memory budgets |
| `sliding_window` | Keeps an `ArrayDeque<Long>` of timestamps over the trailing `1000` ms window. | Strict cap; eliminates boundary doubling spikes | Higher (stores up to `limitPerSecond` timestamps) | Strict SLA enforcement and small-to-medium limits |
| `token_bucket` | Refills continuously at `ratePerSecond` tokens/sec up to bucket capacity = `ratePerSecond`. | Permits short bursts up to `1` second of quota, then paces smoothly | Low (one `double` token count + refill time) | Burst-tolerant telemetry and spiky edge gateways |

Strategy names are normalized case-insensitively (`-` is converted to `_`). Any unrecognized value falls back safely to `fixed_window`. Idle keys are evicted automatically once inactive longer than `idleSeconds`, on a sweep cadence controlled by `cleanupIntervalSeconds`.

## Complete Configuration Reference {#rate-limit-config}

Below is the full `jmqx.broker.rateLimit` block from `config/broker.yaml` with exact default values:

```yaml title="config/broker.yaml"
jmqx:
  broker:
    # Publish rate limit (per second), can be enabled by clientId and/or IP.
    rateLimit:
      # PUBLISH throttling by clientId.
      clientId:
        enabled: false
        perSecond: 0
      # PUBLISH throttling by source IP.
      ip:
        enabled: false
        perSecond: 0
      # PUBLISH limit algorithm: fixed_window / sliding_window / token_bucket.
      publish:
        strategy: fixed_window
      # CONNECT throttling for restart/reconnect storms.
      connect:
        enabled: false
        globalPerSecond: 0
        ipPerSecond: 0
        # CONNECT limit algorithm: fixed_window / sliding_window / token_bucket.
        strategy: fixed_window
      # Rate-limit state cleanup/eviction controls.
      cleanupIntervalSeconds: 60
      idleSeconds: 300
```

| Key | Default | Description |
| --- | --- | --- |
| `jmqx.broker.rateLimit.clientId.enabled` | `false` | Enables per-`clientId` PUBLISH throttling. Only active when `perSecond > 0`. |
| `jmqx.broker.rateLimit.clientId.perSecond` | `0` | Maximum `PUBLISH` packets per second allowed for a single `clientId`. |
| `jmqx.broker.rateLimit.ip.enabled` | `false` | Enables per-source-IP PUBLISH throttling. Only active when `perSecond > 0`. |
| `jmqx.broker.rateLimit.ip.perSecond` | `0` | Maximum `PUBLISH` packets per second allowed from one IP address (beware NAT gateways sharing one IP). |
| `jmqx.broker.rateLimit.publish.strategy` | `fixed_window` | Algorithm for PUBLISH limits: `fixed_window`, `sliding_window`, or `token_bucket`. |
| `jmqx.broker.rateLimit.connect.enabled` | `false` | Enables CONNECT throttling. Active when `globalPerSecond > 0` or `ipPerSecond > 0`. |
| `jmqx.broker.rateLimit.connect.globalPerSecond` | `0` | Broker-wide `CONNECT` attempts permitted per second across all clients (`__global__` key). |
| `jmqx.broker.rateLimit.connect.ipPerSecond` | `0` | Per-source-IP `CONNECT` attempts permitted per second. |
| `jmqx.broker.rateLimit.connect.strategy` | `fixed_window` | Algorithm for CONNECT limits: `fixed_window`, `sliding_window`, or `token_bucket`. |
| `jmqx.broker.rateLimit.cleanupIntervalSeconds` | `60` | Minimum interval between idle-entry eviction sweeps across active limiters. |
| `jmqx.broker.rateLimit.idleSeconds` | `300` | Time an inactive key stays in memory before eviction. |

## Slow-Consumer Backpressure & Shared-Group Eviction {#backpressure}

Rate limiting stops abusive ingress, while backpressure protects broker memory when downstream subscribers read slower than publishers write:

1. **MQTT 5 `Receive Maximum` pacing**: When a client negotiates `Receive Maximum` on `CONNECT`, `BrokerInflightManager` caps concurrent outbound QoS 1/2 packets to that limit (`canSendOutbound`). Resumed inflight messages from a persistent session also count against the new connection's `Receive Maximum` window. Excess messages wait in the session queue; each `PUBACK` or `PUBCOMP` frees exactly one slot and dispatches one deferred message.
2. **Netty high-water-mark writability control**:
   - **QoS 0**: If `!channel.isWritable()`, the broker drops the outbound frame immediately rather than buffering unbounded bytes in direct memory, and increments the metric `jmqx_broker_publish_dropped_not_writable` (Micrometer gauge `jmqx.broker.publish.dropped_not_writable`).
   - **QoS 1 / QoS 2**: Frames are buffered in the session queue instead of being forced onto a saturated socket. When the TCP send buffer drains and Netty fires `onWritabilityChanged`, the broker schedules `drainQueuedMessages` on the channel's `EventLoop`.
3. **Shared subscription strike eviction**: In a `$share/<group>/<filter>` group, a stalled member can drag down throughput or drop work. Configure the strike threshold in `config/shared.yaml`:

```yaml title="config/shared.yaml"
jmqx:
  shared:
    # Maximum members in one shared group.
    maxSubscribersPerGroup: 1000
    # Slow consumer eviction threshold.
    slowConsumerStrikeThreshold: 3
```

Once a subscriber accumulates `slowConsumerStrikeThreshold` consecutive slow-consumer strikes (default `3`), it is evicted from the shared dispatch group so healthy workers continue processing messages without head-of-line blocking. See [Shared Subscriptions](./shared-subscriptions.md) for group balancing and sizing details.

:::tip[Avoid NAT False Positives]
If thousands of cellular or edge sensors connect through a single carrier-grade NAT gateway, rely on `clientId` throttling first and keep `ip.perSecond` generously sized (or disabled) so one noisy device does not lock out neighboring devices behind the same IP.
:::

## Production Presets {#production-presets}

Start from one of these baselines and adjust based on measured peak rates and reconnect recovery targets:

```yaml title="Preset A: Public IoT Fleet (Internet-facing, untrusted edge devices)"
jmqx:
  broker:
    rateLimit:
      clientId:
        enabled: true
        perSecond: 20           # Strict per-device cap
      ip:
        enabled: true
        perSecond: 500          # Allows NAT gateways while blocking floods
      publish:
        strategy: sliding_window
      connect:
        enabled: true
        globalPerSecond: 1000   # Smooths post-outage reconnect storms
        ipPerSecond: 50
        strategy: token_bucket
      cleanupIntervalSeconds: 60
      idleSeconds: 180          # Faster eviction for ephemeral IPs/clients
```

```yaml title="Preset B: High-Throughput Industrial Telemetry (Private VPC, gateways)"
jmqx:
  broker:
    rateLimit:
      clientId:
        enabled: true
        perSecond: 5000         # High ceiling for concentrator gateways
      ip:
        enabled: false          # Trusted internal network; avoid gateway contention
        perSecond: 0
      publish:
        strategy: token_bucket  # Absorbs periodic batch uploads smoothly
      connect:
        enabled: true
        globalPerSecond: 2000
        ipPerSecond: 0
        strategy: fixed_window  # Minimal memory and CPU overhead
      cleanupIntervalSeconds: 60
      idleSeconds: 300
```

## Operations & Observability {#operations}

Watch these signals in production to catch throttling and slow consumers early:

- **Prometheus / Micrometer metrics**: Alert on sustained increases in `jmqx_broker_publish_dropped_not_writable` (QoS 0 drops caused by unwritable client sockets). See [Observability & Admin Console](../deployment-and-ops/observability-and-console.md) for dashboards and scrape configuration.
- **Structured logs**:
  - `[RATE_LIMIT] connect throttled type=global|ip ...` indicates reconnect storms or overly tight `connect.*` limits.
  - `[RATE_LIMIT] publish throttled type=clientId|ip ...` identifies noisy devices or misconfigured publish loops.
- **Sizing `sliding_window` memory**: Avoid pairing `sliding_window` with very large `perSecond` values (for example, `> 10000`) across tens of thousands of keys, because each key retains an `ArrayDeque` of recent timestamps. Prefer `token_bucket` or `fixed_window` for high-rate gateways.
- **Cross-reference**: For full broker listener, session, and TLS settings alongside `rateLimit`, see the [Configuration Reference](../best-practices/configuration-reference.md).
