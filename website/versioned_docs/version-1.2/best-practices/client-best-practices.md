---
sidebar_position: 1
title: "Client Best Practices & Pre-Launch Checklist"
description: "Production guidelines for MQTT client identity, exponential reconnect backoff, KeepAlive and Will Delay tuning, QoS selection with idempotent consumers, topic design, and a 10-item pre-launch checklist."
---

Well-behaved brokers can still be overwhelmed by misconfigured device fleets. Duplicate client IDs trigger infinite session-takeover loops, tight reconnect timers turn a brief blip into a thundering herd, and unbounded persistent sessions silently exhaust memory and disk.

This guide documents client-side engineering patterns that pair cleanly with JMQX's session, routing, rate-limiting, and QoS semantics, followed by a 10-item production pre-launch readiness checklist.

## 1. Client Identity & Reconnect Storm Protection

### Unique `clientId` & Avoiding `0x8E` Kick Loops

JMQX enforces strict MQTT session uniqueness: two live connections cannot share the same `clientId`. When a second client authenticates with an active ID, `BrokerSessionCoordinator` performs an atomic takeover and sends MQTT 5.0 `DISCONNECT` with reason code `0x8E` (`Session Taken Over`) to the displaced connection (see [Client & Session](../domain-model/client-and-session.md)).

If two devices accidentally share a hardcoded or duplicated `clientId` (for example, cloned firmware images or container replicas using a static prefix), both clients enter a **kick loop**: Device A connects → kicks B (`0x8E`) → B immediately reconnects → kicks A (`0x8E`), saturating authentication backends and TLS handshakes.

- **Use deterministic, globally unique IDs** for stateful devices: e.g., `<tenant>-<region>-<deviceSerial>` or `<productKey>.<deviceId>`.
- **Use empty `clientId` with `cleanStart=true`** for ephemeral publishers or diagnostic tools. JMQX assigns `jmqx-<uuid>` automatically in both MQTT 3.1.1 and MQTT 5.0 (returning the assigned ID in `CONNACK` for MQTT 5.0).
- **Stop auto-reconnecting blindly on `0x8E`**: log an alert, emit a telemetry counter, and apply an elevated backoff (or require operator intervention) because another live peer legitimately holds that identity.

### Randomized Exponential Reconnect Backoff (with Jitter)

When a broker node restarts, drains via `POST /api/v2/node/drain`, or loses network reachability, thousands of devices disconnect at the exact same second. Fixed retry intervals (such as "reconnect every 1 second") concentrate the entire fleet onto the exact same retry wave, tripping `jmqx.broker.rateLimit.connect.*` limits (see [Rate Limiting & Flow Control](../features/rate-limiting-and-flow-control.md)).

Use **capped exponential backoff with full jitter** so reconnection traffic spreads smoothly across time:

```python
import random
import time

def connect_with_backoff(client, base_delay=1.0, max_delay=60.0):
    attempt = 0
    while True:
        try:
            rc = client.connect()
            if rc == 0:
                return
            if rc == 0x8E:  # MQTT 5.0 Session Taken Over
                # Back off aggressively to prevent kick loops across duplicate IDs
                time.sleep(max_delay + random.uniform(0, 30.0))
                continue
        except Exception:
            pass

        # Full jitter: uniform random delay in [0, min(max_delay, base * 2^attempt)]
        cap = min(max_delay, base_delay * (2 ** attempt))
        sleep_seconds = random.uniform(0.0, cap)
        time.sleep(sleep_seconds)
        attempt = min(attempt + 1, 10)
```

```mermaid
flowchart LR
    A["Disconnect / Error"] --> B{"Reason == 0x8E?"}
    B -- Yes --> C["Alert + Long Backoff<br/>(60s + jitter)"]
    B -- No --> D["Compute Cap:<br/>min(60s, base * 2^attempt)"]
    D --> E["Sleep random(0, cap)"]
    E --> F["Attempt CONNECT"]
    F -- OK --> G["Reset attempt = 0"]
    F -- Fail --> B
```

:::tip Pair client backoff with broker connect throttling
Even with well-behaved firmware, enable `jmqx.broker.rateLimit.connect` (`globalPerSecond` and `ipPerSecond` with `token_bucket`) as a server-side guardrail against buggy third-party SDKs during failover.
:::

## 2. KeepAlive & `Will Delay Interval` Tuning

JMQX sets the Netty read idle timeout to `KeepAlive × 1.5` once `CONNECT` completes (falling back to `jmqx.broker.readerIdleSeconds`, default `120`, before `CONNECT`). Choosing the right balance between fast dead-peer detection and mobile battery/network stability prevents false disconnects and phantom LWT alerts.

| Fleet Profile | Recommended `KeepAlive` | Idle Disconnect (`1.5×`) | MQTT 5.0 `Will Delay Interval` | Rationale |
| --- | --- | --- | --- | --- |
| Industrial LAN / wired PLC | `30s`–`60s` | `45s`–`90s` | `0s`–`10s` | Low packet loss; fast offline detection matters |
| Office Wi-Fi / gateway | `60s` | `90s` | `15s`–`30s` | Tolerates brief AP roaming without flapping |
| Cellular (4G/5G) / vehicle | `120s`–`180s` | `180s`–`270s` | `30s`–`120s` | Survives NAT resets, tunnels, and handoffs |
| LPWAN / NB-IoT / battery | `300s`–`600s` | `450s`–`900s` | `120s`–`300s` | Minimizes radio wake-ups and data cost |

:::warning Do not omit `Will Delay Interval` for mobile fleets
Without MQTT 5.0 `Will Delay Interval`, every momentary cellular drop immediately publishes an offline Last Will message—even if the device reconnects 2 seconds later. Setting a delay of `30s`–`120s` cancels spurious wills when the same `clientId` resumes its session before the timer expires.
:::

Also set `jmqx.broker.maxWillPayloadBytes` (default `1048576` bytes / 1 MiB) conservatively if you accept untrusted clients, and remember that load balancers or NAT gateways sitting in front of JMQX must have a TCP idle timeout **strictly greater** than `1.5 × KeepAlive` (see [TLS & Load Balancing](../deployment-and-ops/tls-and-load-balancing.md)).

## 3. QoS Selection Matrix & Idempotent Consumers

Higher QoS is never "free": each step adds network round trips, inflight window pressure, and storage I/O (see [Message & QoS](../domain-model/message-and-qos.md) and [Persistence & Durability](../features/persistence-and-durability.md)).

| QoS | Handshake & Round Trips | Broker Persistence Path | Best Use Cases | Avoid For |
| --- | --- | --- | --- | --- |
| **QoS 0** (At most once) | Fire-and-forget (`1` packet) | None (pure memory) | High-frequency sensor telemetry, GPS pings, metrics where next sample supersedes the last | Billing, commands, state transitions |
| **QoS 1** (At least once) | `PUBLISH` → `PUBACK` (`1` RTT) | `cf_qos1` (async batch under `balanced`) | Commands, alarms, device telemetry, rule-engine inputs paired with idempotency | Strict no-duplicate side effects without consumer dedup |
| **QoS 2** (Exactly once) | `PUBLISH` → `PUBREC` → `PUBREL` → `PUBCOMP` (`2` RTT) | `cf_qos2` (dual-phase inflight state) | Rare low-rate financial/control operations where downstream cannot deduplicate | High-throughput telemetry or cellular links with high RTT |

### Why QoS 1 + Idempotency Key Beats QoS 2 at Scale

At 15,000+ msg/s, QoS 2 doubles network round trips, holds broker inflight slots twice as long, and serializes both sender and receiver state transitions in RocksDB. Moreover, MQTT QoS 2 only guarantees exactly-once delivery **between client and broker**—once a message crosses into Kafka, JDBC, Webhook, or a backend microservice, end-to-end delivery becomes at-least-once anyway.

Use **QoS 1 with a deterministic idempotency key** instead:

1. Include a unique `msgId` (or `deviceId + sequenceNumber + timestamp`) inside the JSON payload or MQTT 5.0 **User Properties** (`idempotency-key`).
2. Keep downstream consumers idempotent via database `UNIQUE` constraints / `INSERT ... ON CONFLICT DO NOTHING`, Redis `SET NX EX`, or upsert semantics keyed by `(device_id, seq)`.
3. Track MQTT 5.0 `Receive Maximum` on both sides so slow consumers apply natural backpressure rather than overflowing outbound queues.

## 4. Topic Hierarchy, Topic Alias & Anti-Patterns

### Recommended Topic Design

Structure topics from broad ownership down to specific entities so ACL prefix checks and wildcard routing stay fast and selective (see [Topic & Subscription](../domain-model/topic-and-subscription.md)):

```text
<env>/<tenant>/<product>/<deviceId>/<direction>/<metric>
```

Examples:

- Telemetry uplink: `prod/acme/thermostat/dev-0042/up/temp`
- Command downlink: `prod/acme/thermostat/dev-0042/down/cmd`
- State / retained shadow: `prod/acme/thermostat/dev-0042/state/online`
- Shared consumer group: `$share/ingest-workers/prod/acme/thermostat/+/up/+`

### MQTT 5.0 `Topic Alias`

When a device publishes thousands of messages per minute to the same long topic string, repeating a 48-byte topic name wastes bandwidth and parsing CPU. With MQTT 5.0 **Topic Alias**:

1. On the first `PUBLISH`, send the full topic name plus `Topic Alias = 1`.
2. On subsequent `PUBLISH` packets over the same TCP connection, send an empty topic string `""` with `Topic Alias = 1`.
3. Re-register aliases after every reconnect because alias mappings are **connection-scoped**, not session-scoped.

### Common Anti-Patterns to Avoid

| Anti-Pattern | Failure Mode | Better Alternative |
| --- | --- | --- |
| Subscribing to root `#` in application clients | Receives every tenant's traffic and `$SYS` restrictions block system topics; saturates a single TCP socket | Scope subscriptions to specific prefixes and use `$share/<group>/<filter>` for backend fan-in |
| Embedding timestamps or UUIDs in topic names | Explosive cardinality bloats exact/wildcard trie caches and ruins subscription reuse | Put timestamps, request IDs, and trace IDs in payload or MQTT 5.0 User Properties |
| Leading slash (`/sensors/1/temp`) | Creates an empty root topic level `""`, breaking ACLs and `+` wildcard depth expectations | Omit leading slashes: `sensors/1/temp` |
| Unbounded never-expiring sessions (`0xFFFFFFFF` / `persistentExpirySeconds=0`) | Decommissioned devices leave ghost sessions accumulating offline QoS 1/2 queues indefinitely | Set realistic `Session Expiry Interval` (e.g., `86400`–`604800`s) and keep `jmqx.broker.session.persistentExpirySeconds=604800` |
| Publishing high-rate telemetry with `retain=true` | Triggers continuous RocksDB writes and cache churn up to `maxPersistedEntries` | Use `retain=true` only for slow-changing state/shadow snapshots |
| Mixing slow sinks with critical alerts in one rule | Webhook/JDBC latency spikes stall shared dispatch budgets | Split rules by sink SLA and use async batching (see [Rule Engine](../features/rule-engine.md)) |

:::note Clean sessions and MQTT 5.0 expiry
Remember that in MQTT 5.0, `cleanStart=false` alone does **not** persist a session after disconnect. If the client omits `Session Expiry Interval`, it defaults to `0` and JMQX discards the session immediately on disconnect.
:::

## 5. Production Pre-Launch Readiness Checklist (10 Items) {#pre-launch-checklist}

Complete every check below before promoting a JMQX fleet to production:

1. **Unique `clientId` & `0x8E` handling**: Verified no duplicate IDs across firmware/containers; clients alert and back off on MQTT 5.0 `0x8E` instead of tight kick loops.
2. **Randomized exponential reconnect backoff**: Verified full jitter (e.g., `1s` → `60s` cap) is active on all device SDKs and backend consumers.
3. **KeepAlive & `Will Delay Interval` tuned**: Matched to network tier; upstream LB/NAT idle timeouts exceed `1.5 × KeepAlive`.
4. **Session expiry bounded**: MQTT 5.0 clients send explicit `Session Expiry Interval` (no accidental `0` or careless `0xFFFFFFFF`); MQTT 3.1.1 uses `jmqx.broker.session.persistentExpirySeconds` (`604800` default).
5. **QoS & idempotency verified**: High-throughput telemetry uses QoS 0 or QoS 1 + idempotency key; QoS 2 is reserved strictly for low-volume edge cases.
6. **Topic hierarchy & ACL least-privilege**: No root `#` subscriptions, no leading slashes, no timestamps in topics; [Authentication](../features/authentication.md) and [Authorization](../features/authorization.md) chains are enabled with `defaultAllow: false`.
7. **TLS/mTLS & rotated Admin credentials**: MQTTS (`8883`), WSS (`8084`), and Admin Console TLS (`18081`) are enabled with valid certificates; the initial admin password was set via `-Djmqx.admin.auth.password` or rotated via the console (see [Admin Console](../deployment-and-ops/admin-console.md)).
8. **Rate limiting & retained caps active**: `jmqx.broker.rateLimit.connect` / `clientId` protect against runaway clients; `jmqx.retained.maxEntries` / `maxBytes` / `maxPersistedBytes` are sized with `overflowStrategy: evict_lru`.
9. **Observability & alerts wired**: Prometheus scrapes `/metrics`, Grafana dashboards track connection churn, `0x8E` takeovers, inflight queue depth, and rule sink drops (see [Observability & Tracing](../deployment-and-ops/observability-and-tracing.md)).
10. **Failure drills executed**: Completed leader kill, Core restart, brief Replicant disconnect, and `POST /api/v2/node/drain` migration drills from [Cluster Failure Drills](../deployment-and-ops/failure-drills.md).

## Next Steps

- Size hardware and reproduce baseline throughput in [Benchmarks & Tuning](./benchmarks-and-tuning.md).
- Verify every listener, timeout, and rate-limit setting in [Configuration Reference](./configuration-reference.md).
- Inspect runtime APIs and drain endpoints in the [REST API Reference](/api).
