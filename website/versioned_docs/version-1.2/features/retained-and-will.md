---
sidebar_position: 2
title: "Retained Messages & Will (LWT)"
description: "Store last-known topic state with dual-tier memory/RocksDB limits and deliver reliable Last Will and Testament notifications with MQTT 5 Will Delay, reconnect cancellation, and CONNECT-time ACL enforcement."
---

JMQX provides two complementary state-continuity primitives defined by MQTT:

- **Retained Messages**: Persist the latest message per topic so newly subscribed clients immediately receive current state without waiting for the next publish.
- **Last Will and Testament (Will / LWT)**: Register a deferred notification during `CONNECT` that JMQX publishes if the client disconnects unexpectedly or requests it via `DISCONNECT(0x04)`.

Both features persist into column families (`cf_retained` and `cf_will`) of the unified embedded RocksDB engine described in [Persistence & Durability](./persistence-and-durability.md).

## What is a Retained Message? {#what-is-retained}

Think of a retained message like a **bulletin board pinned post**. With normal MQTT publishing, messages are ephemeral—if a dashboard or mobile app subscribes *after* a sensor sent its reading, it has already missed that update and must sit around waiting for the next publish.

Setting `retain=true` pins the single latest message to that topic so every new subscriber immediately sees the current state the moment it joins (for example, a device's `online` / `offline` status, firmware version, or last thermostat setpoint). To take the note down, publish an **empty (zero-byte) payload** with `retain=true` on the same topic.

<DocDiagram name="retained-message" />

## What is a Will Message (LWT)? {#what-is-will}

Think of a Will message like an **emergency contact note left at check-in**. When a device loses power, crashes, or drops off cellular coverage, it physically cannot send a polite "I am going offline" message—the connection simply disappears.

Instead, the device registers a pre-written note (topic, payload, and QoS) with the broker during `CONNECT`. If the connection later closes abnormally, JMQX automatically delivers that note to interested subscribers; if the device disconnects cleanly with `DISCONNECT(0x00)`, the note is discarded. With MQTT 5.0 `Will Delay`, JMQX can also wait briefly before posting the note so a momentary Wi-Fi blip followed by a quick reconnect does not trigger a false offline alarm.

## Core Concepts & Flow {#architecture}

### Retained Messages Lifecycle

- **Set / Overwrite**: Publishing a non-empty payload with `retain=true` stores (or replaces) the retained entry for that exact topic and replicates it across the cluster together with its expiry deadline.
- **Clear**: Publishing a **zero-byte (empty) payload** with `retain=true` deletes the retained message for that topic and clears the replicated copy.
- **Replay flag preservation (MQTT-3.3.1-9)**: When JMQX replays a retained message to a newly subscribing client, the outbound `RETAIN` flag is preserved as `1` (true).
- **Message Expiry cleanup**: If an MQTT 5.0 retained message carries a `Message Expiry Interval`, JMQX tracks the deadline and cleans up expired entries so stale values are never replayed—even after cluster replication or broker restart.
- **Dual-tier capacity control**: Retained messages live in a bounded **in-memory LRU cache** backed by a bounded **RocksDB disk tier** (`cf_retained`). When either tier exceeds its limit, `jmqx.retained.overflowStrategy` applies:
  - `evict_lru` (default): Evicts the least recently used retained entries from **both memory and disk** to stay within configured caps.
  - `reject_new`: Leaves existing entries untouched and rejects incoming retained messages until space is freed.

### Last Will (LWT) Lifecycle

When an MQTT client connects with a Will flag, JMQX validates the Will **before** accepting the session:

1. Rejects `CONNECT` if the Will payload exceeds `jmqx.broker.maxWillPayloadBytes` (default `1048576` bytes / 1 MiB).
2. Evaluates the **Will topic against the `PUBLISH` ACL during `CONNECT`**. Unauthorized Will topics fail `CONNECT` immediately with reason code `0x87` (`Not authorized`, MQTT 5.0) or `5` (MQTT 3.1.1)—preventing clients from planting unauthorized delayed messages.
3. Persists the Will (including MQTT 5.0 `Will Delay Interval` and `Message Expiry`) to `cf_will` when `jmqx.will.persist.enabled=true`.

On disconnect, JMQX evaluates the effective delay as `min(Will Delay Interval, Session Expiry Interval)`:

<DocDiagram name="will-message-lwt" />

## Protocol Semantics & Edge Cases {#protocol-semantics}

| Event | Broker Behavior | Reason Code / Result |
| --- | --- | --- |
| `PUBLISH` with `retain=true`, payload > 0 bytes | Stores/replaces retained entry (subject to `maxPayloadBytes` & tier limits). | Replicated with expiry. |
| `PUBLISH` with `retain=true`, payload = 0 bytes | Deletes retained entry for that topic. | Cleared across cluster. |
| New `SUBSCRIBE` matching retained topic | Replays entry if not expired. | Outbound `RETAIN=1` (`MQTT-3.3.1-9`). |
| `CONNECT` with Will payload > `maxWillPayloadBytes` | Connection rejected before session creation. | Rejected `CONNACK`. |
| `CONNECT` with Will topic denied by `PUBLISH` ACL | Connection rejected; Will is never stored. | `0x87` (MQTT 5.0) / `5` (MQTT 3.1.1). |
| `DISCONNECT(0x00)` (Normal Disconnection) | Graceful close; Will is discarded. | No Will published. |
| `DISCONNECT(0x04)` (Disconnect with Will Message) | Explicit request to publish the registered Will. | Will triggered. |
| Abnormal drop with `Will Delay` + `Session Expiry` | Waits `min(Will Delay, Session Expiry)`. | Reconnect inside window cancels Will. |

## Configuration Reference {#configuration}

Retained and Will persistence settings live in `config/retained.yaml`; the Will payload ceiling lives in `config/broker.yaml`.

```yaml title="config/retained.yaml"
jmqx:
  retained:
    # Enable retained feature globally.
    enabled: true
    # Legacy standalone RocksDB path (used only when unified engine is not provided).
    rocksdb:
      path: data/retained-rocksdb
    # Retained in-memory cache limits.
    maxEntries: 100000
    maxBytes: 268435456
    maxPayloadBytes: 1048576
    # Limits of what is kept on disk (0 = unlimited). Exceeded limits follow overflowStrategy as well:
    # evict_lru deletes the least recently used retained messages from disk, reject_new refuses new ones.
    maxPersistedEntries: 1000000
    maxPersistedBytes: 1073741824
    # Overflow policy: evict_lru or reject_new.
    overflowStrategy: evict_lru
  # Will message persistence (uses cf_will in unified engine).
  will:
    persist:
      enabled: true
      rocksdb:
        path: data/will-rocksdb
```

```yaml title="config/broker.yaml"
jmqx:
  broker:
    # Maximum allowed WILL payload bytes. CONNECT is rejected when exceeded.
    maxWillPayloadBytes: 1048576
```

| Parameter | Type | Default | Description |
| --- | --- | --- | --- |
| `jmqx.retained.enabled` | `boolean` | `true` | Enables or disables retained messages globally. |
| `jmqx.retained.maxEntries` | `int` | `100000` | Maximum retained entries kept in the in-memory LRU cache. |
| `jmqx.retained.maxBytes` | `long` | `268435456` | Maximum memory footprint (256 MiB) for cached retained messages. |
| `jmqx.retained.maxPayloadBytes` | `int` | `1048576` | Maximum payload size (1 MiB) for a single retained message. |
| `jmqx.retained.maxPersistedEntries` | `long` | `1000000` | Maximum retained entries kept on disk (`0` = unlimited). |
| `jmqx.retained.maxPersistedBytes` | `long` | `1073741824` | Maximum disk bytes (1 GiB) kept in `cf_retained` (`0` = unlimited). |
| `jmqx.retained.overflowStrategy` | `enum` | `evict_lru` | `evict_lru` (evicts LRU entries from **both** memory and disk) or `reject_new`. |
| `jmqx.will.persist.enabled` | `boolean` | `true` | Persists registered Will messages into `cf_will` so pending Wills survive restarts. |
| `jmqx.broker.maxWillPayloadBytes` | `int` | `1048576` | Maximum Will payload size (1 MiB); `CONNECT` is refused if exceeded. |

:::note Legacy Standalone Paths
`jmqx.retained.rocksdb.path` (`data/retained-rocksdb`) and `jmqx.will.persist.rocksdb.path` (`data/will-rocksdb`) are only used if the unified RocksDB engine is disabled or absent. By default, both store inside `data/jmqx-rocksdb`.
:::

## Verification & Metrics {#verification}

### Publish, Replay, and Clear a Retained Message

```bash
# 1. Store a retained message with a 60s expiry
mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -t 'devices/pump-1/status' -m 'online' -r \
  -D publish message-expiry-interval 60

# 2. Verify a new subscriber receives it immediately with retain=1
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -t 'devices/pump-1/status' -C 1 -v

# 3. Clear the retained message with an empty payload and retain=true
mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -t 'devices/pump-1/status' -n -r
```

### Verify Will Delay & Cancellation

```bash
# Subscriber watching device status
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -t 'devices/dev-1/lwt'

# Client with Will Delay = 10s and Session Expiry = 30s
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i dev-1 -c -t 'cmd/dev-1' \
  --will-topic 'devices/dev-1/lwt' --will-payload 'offline' --will-qos 1 \
  -D connect session-expiry-interval 30 \
  -D will will-delay-interval 10
```

Kill the client abruptly (`kill -9`): if it does not reconnect within `10s`, the subscriber receives `offline`. Reconnect `dev-1` within `10s` to cancel the pending Will.

### Prometheus Retained Metrics

All five retained gauges are exported by `BrokerMetricsRegistry` (see [Observability & Console](../deployment-and-ops/observability-and-tracing.md)):

| Prometheus Metric | Description |
| --- | --- |
| `jmqx_retained_entries` | Current count of retained entries managed by the store. |
| `jmqx_retained_bytes` | Current total bytes of retained payloads. |
| `jmqx_retained_evicted` | Cumulative retained entries evicted under `evict_lru`. |
| `jmqx_retained_rejected_capacity` | Cumulative retained messages rejected due to tier capacity (`reject_new`). |
| `jmqx_retained_rejected_too_large` | Cumulative retained messages rejected because payload exceeded `maxPayloadBytes`. |

Alert if `rate(jmqx_retained_evicted[5m]) > 0` or `rate(jmqx_retained_rejected_capacity[5m]) > 0`—that signals devices are publishing retained payloads to unbounded dynamic topic IDs.

## Production Gotchas & Related Docs {#gotchas}

- **High-cardinality retained topics**: Never set `retain=true` on per-event topics (such as `logs/{deviceId}/{timestamp}`). It fills both memory and the `1,000,000`-entry / `1 GiB` disk budget and triggers continuous LRU eviction.
- **`evict_lru` affects disk too**: When `maxPersistedEntries` or `maxPersistedBytes` is exceeded under `evict_lru`, JMQX deletes least recently used records from `cf_retained` on disk—not only from RAM. Switch to `reject_new` if existing retained keys are critical control state that must never disappear.
- **Will ACL surprise during rollout**: Devices that previously connected successfully without ACLs may suddenly fail `CONNECT` (`0x87` / `5`) once ACLs are enabled if their Will topic lacks `PUBLISH` permission. Always grant `PUBLISH` on both telemetry and LWT topics.
- **Short `Session Expiry` truncates `Will Delay`**: Remember `min(Will Delay, Session Expiry)`. If a device sets `Will Delay = 60s` but `Session Expiry = 10s`, the Will fires at `10s` when the session expires.

**Related docs:** [Client & Session](../domain-model/client-and-session.md) · [Message & QoS](../domain-model/message-and-qos.md) · [Persistence & Durability](./persistence-and-durability.md) · [Authorization (ACL)](./authorization.md) · [Observability & Console](../deployment-and-ops/observability-and-tracing.md)
