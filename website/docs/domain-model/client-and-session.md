---
sidebar_position: 2
title: "Client & Session"
description: "Learn how JMQX assigns client identities, resolves username fallbacks, manages MQTT 3.1.1 vs 5.0 session expiry, serializes session takeover, and drains offline message queues safely."
---

In MQTT, a **Client** is a network connection bound to a logical **Session** identified by `clientId`. While a TCP/WebSocket connection is ephemeral, a Session can outlive reconnects—preserving subscriptions, QoS 1/2 inflight state, and queued offline messages.

This page details how JMQX handles client identity, authentication fallbacks, expiry semantics, atomic session takeover, and bounded offline delivery.

## Client Identity & Username Fallback

Every client begins with a `CONNECT` packet processed by `ConnectProcessor`.

### `clientId` Assignment & Rejection

| Protocol | `clientId` in `CONNECT` | `cleanStart` / `cleanSession` | JMQX Behavior |
| --- | --- | --- | --- |
| MQTT 5.0 | Non-empty | `true` or `false` | Accepted as-is (subject to blacklist & auth) |
| MQTT 5.0 | Empty / blank | `true` | Assigns `jmqx-<uuid>` and returns it in `CONNACK` (`Assigned Client Identifier`) |
| MQTT 5.0 | Empty / blank | `false` | Rejected with reason code `0x85` (`Client Identifier not valid`) |
| MQTT 3.1.1 | Non-empty | `true` or `false` | Accepted as-is |
| MQTT 3.1.1 | Empty / blank | `true` | Assigns `jmqx-<uuid>` per MQTT 3.1.1 §3.1.3.1 (e.g., `mosquitto_pub -V 311` without `-i`) |
| MQTT 3.1.1 | Empty / blank | `false` | Rejected with `IDENTIFIER_REJECTED` |

:::note Protocol detail
Unlike brokers that reject empty `clientId` values on MQTT 3.1.1, JMQX implements MQTT 3.1.1 §3.1.3.1 and assigns `jmqx-<uuid>` when `cleanSession=true` in **both** MQTT 3.1.1 and MQTT 5.0. In MQTT 5.0, the assigned ID is explicitly returned in the `CONNACK` property header.
:::

### Username Fallback Order

When authentication plugins or ACL matchers inspect the connecting username, `ConnectProcessor.resolveConnectUsername(...)` applies a deterministic three-step fallback:

1. **`CONNECT` payload `userName`**: Used first if present and non-blank.
2. **WebSocket `?username=` query parameter**: Captured into channel attribute `WS_USERNAME` during the HTTP upgrade handshake when `CONNECT.userName` is omitted.
3. **`clientId`**: Final fallback when neither `CONNECT.userName` nor the WebSocket query parameter is provided.

This ensures auth rules, audit logs, and ACL placeholders always receive a non-null principal identifier.

## Session Expiry Matrix

A session's lifetime after disconnect depends on both the protocol version and the session flags sent in `CONNECT`:

| Protocol | `cleanStart` / `cleanSession` | Expiry Control | Stored Duration After Disconnect |
| --- | --- | --- | --- |
| MQTT 5.0 | `true` | `Session Expiry Interval = 0` (or omitted) | Destroyed immediately on disconnect |
| MQTT 5.0 | `true` | `Session Expiry Interval = N` (`1..0xFFFFFFFE`) | Survives `N` seconds; starts clean with `sessionPresent = false` |
| MQTT 5.0 | `false` | `Session Expiry Interval = 0` | Destroyed immediately on disconnect (can still resume an existing unexpired session) |
| MQTT 5.0 | `false` | `Session Expiry Interval = N` (`1..0xFFFFFFFE`) | Survives `N` seconds; resumes with `sessionPresent = true` if found |
| MQTT 5.0 | `true` or `false` | `Session Expiry Interval = 0xFFFFFFFF` | **Never expires** (persists until replaced or explicitly deleted) |
| MQTT 3.1.1 | `true` (`1`) | Not configurable | Destroyed immediately on disconnect |
| MQTT 3.1.1 | `false` (`0`) | `jmqx.broker.session.persistentExpirySeconds` | Survives configured seconds (default `604800` = 7 days; `0` = never expire) |

:::warning Clean session vs. expiry
In MQTT 5.0, `cleanStart=false` alone does **not** guarantee persistence. If a client omits `Session Expiry Interval` (default `0`), its session is discarded the moment it disconnects. Always set an explicit interval (or `0xFFFFFFFF`) for durable MQTT 5.0 consumers.
:::

## Atomic Session Takeover (`0x8E`)

Two live connections may not share the same `clientId`. When a new client authenticates with an active `clientId`, JMQX performs a serialized takeover coordinated by `BrokerSessionCoordinator` so old disconnect cleanup can never race against new session creation:

```mermaid
sequenceDiagram
  participant Old as Old Client (same clientId)
  participant Broker as JMQX Broker (Coordinator)
  participant Core as Core Quorum (Cluster Mode)
  participant New as New Client (same clientId)

  New->>Broker: CONNECT (clientId = "sensor-01")
  Note over Broker: Auth, blacklist & Will validation pass
  Broker->>Core: Claim session ownership for "sensor-01"
  Core-->>Broker: Ownership transferred (old node notified if remote)
  Broker->>Old: DISCONNECT (0x8E Session Taken Over, MQTT 5.0)
  Note over Broker,Old: Close old channel and mark takeover flag
  par Serialized & Idempotent Cleanup
    Broker->>Broker: Detach old channel WITHOUT deleting new session
    Note over Broker: Suppress duplicate Will publication on old teardown
  and New Session Activation
    Broker->>Broker: Attach new channel & restore subscriptions/inflight
    Broker->>New: CONNACK (sessionPresent = true/false)
    Broker->>New: Replay queued offline messages (paced by Receive Maximum)
  end
```

Key guarantees during takeover:

- **Explicit MQTT 5.0 notification**: The displaced MQTT 5.0 client receives `DISCONNECT (0x8E Session Taken Over)` before its socket closes, signaling that it should back off rather than immediately fighting the new client in a reconnect loop.
- **No accidental session deletion**: The old channel's close listener runs serialized with new session activation and checks channel identity idempotently, so delayed TCP teardown never wipes the new session's subscriptions or inflight entries.
- **No duplicate Will messages**: Because ownership moved cleanly to the new connection, the broker does not emit spurious Last Will and Testament (LWT) messages for the displaced socket.

## Offline Message Queue & Crash-Safe Drain

Each persistent session owns a thread-safe, bounded `OfflineMessageQueue` to absorb QoS 1 and QoS 2 messages while the client is offline or backpressured by flow control.

### Capacity, Overflow & Expiry

| Property | Default | Details |
| --- | --- | --- |
| Queue capacity | `1000` messages / session | Defined by `OfflineMessageQueue.DEFAULT_MAX_CAPACITY` |
| Overflow policy | `DROP_OLDEST` | Evicts oldest queued item to admit the newest; enum also supports `DROP_NEWEST` and `DISCONNECT` |
| Message expiry | Enforced on enqueue **and** drain | Messages whose MQTT 5.0 `Message Expiry Interval` has elapsed are discarded immediately before delivery |
| Persistence | Unified RocksDB (`cf_offline`) | Survives broker restarts when durability is `balanced` or `strict` (see [Persistence & Durability](../features/persistence-and-durability.md)) |

### Crash-Safe Drain & `Receive Maximum` Pacing

On reconnect with `sessionPresent = true`, JMQX replays pending outbound state in two strict steps:

1. **Paced by `Receive Maximum`**: JMQX respects the client's MQTT 5.0 `Receive Maximum` header (default `65535` if omitted or on MQTT 3.1.1). It will never push more unacknowledged QoS 1/2 packets than the client's advertised window allows.
2. **Delete-after-persist drain**: When draining an item from `OfflineMessageQueue` into active outbound inflight delivery, JMQX removes the queued copy **only after** the QoS 1/2 inflight entry is persisted. If the broker crashes mid-reconnect, the message remains safely queued instead of being lost.

## Configuration & Key Metrics

Relevant keys in `jmqx-app/src/main/resources/config/broker.yaml`:

```yaml
jmqx:
  broker:
    # Read idle timeout in seconds (0 disables read idle check).
    readerIdleSeconds: 120
    # MQTT 3.1.1 cleanSession=0 survival after disconnect (seconds).
    # Default: 604800 (7 days). Set 0 to keep forever.
    session:
      persistentExpirySeconds: 604800
    # Maximum allowed WILL payload bytes (CONNECT rejected if exceeded).
    maxWillPayloadBytes: 1048576
```

For connection rate limiting during reconnect storms (`rateLimit.connect.*`), see [Rate Limiting & Flow Control](../features/rate-limiting-and-flow-control.md).

## Common Gotchas & Best Practices

- **Prevent reconnect wars (`0x8E` loops)**: If two edge gateways accidentally share a hardcoded `clientId`, each reconnect sends `0x8E` to the other indefinitely. Always derive `clientId` from a unique hardware serial/IMEI/UUID, or use empty `clientId` with `cleanStart=true` for ephemeral publishers.
- **Avoid MQTT 3.1.1 zombie sessions**: With the default `persistentExpirySeconds: 604800`, decommissioned devices that used `cleanSession=0` keep accumulating offline queues for 7 days. Set `cleanSession=1` for stateless telemetry producers.
- **Tune `Receive Maximum` on constrained clients**: Embedded MCUs with small TLS buffers should advertise a modest `Receive Maximum` (for example, `16` or `32`) in MQTT 5.0 `CONNECT` so reconnect drains do not overwhelm RAM.
- **Size `maxWillPayloadBytes` intentionally**: Oversized Will payloads are rejected during `CONNECT` before authentication completes. Keep Will payloads compact (typically JSON under 4 KB).

## Related Guides

- [Topic & Subscription](topic-and-subscription.md) — How subscriptions attach to a session and enforce limits.
- [Message & QoS](message-and-qos.md) — How `BrokerInflightManager` tracks replayed QoS 1/2 deliveries.
- [Retained & Will](../features/retained-and-will.md) — Will delay intervals and persistence details.
- [Rate Limiting & Flow Control](../features/rate-limiting-and-flow-control.md) — Throttling `CONNECT` storms and `PUBLISH` bursts.
