---
sidebar_position: 2
title: "MQTT 3.1.1 & 5.0 Protocol Support"
description: "Complete MQTT 3.1.1 vs 5.0 capability matrix, lifecycle behavior, runnable client examples, reason codes, CI interoperability matrix, and honest known boundaries."
---

JMQX provides full MQTT 3.1.1 conformance and core MQTT 5.0 support—covering reliable QoS 0/1/2 delivery, session recovery, flow control, topic aliases, subscription options, property pass-through, and explicit reason codes—so mixed fleets of legacy embedded devices and modern MQTT 5.0 services can interoperate cleanly.

## 1. What Problem It Solves & Capability Matrix {#mqtt-matrix}

Real-world IoT deployments rarely upgrade every device simultaneously. JMQX bridges MQTT 3.1.1 and MQTT 5.0 publishers/subscribers on the same listeners while exposing deterministic flow control and clear protocol errors rather than silent disconnects.

| Feature | MQTT 3.1.1 | MQTT 5.0 | Behavior & When to Use It |
| --- | --- | --- | --- |
| **QoS 0 / 1 / 2** | ✓ | ✓ | At-most-once (`0`) for high-rate telemetry, at-least-once (`1`) for commands/state, exactly-once (`2`) for critical transactions. Global ceiling: `jmqx.broker.maxQos` (default `2`). |
| **Clean Start & Session Expiry** | `cleanSession` | ✓ | Controls whether subscriptions and offline queues survive disconnects. MQTT 5.0 supports `0` (immediate discard), finite seconds, or `0xFFFFFFFF` (never expire). MQTT 3.1.1 `cleanSession=0` sessions expire after `jmqx.broker.session.persistentExpirySeconds` (default `604800` / 7 days; `0` = never expire). |
| **Server-Assigned ClientId** | ✓ (empty with `cleanSession=true`) | ✓ | Assigns `jmqx-<uuid>` when `clientId` is empty and `cleanSession=true` in MQTT 3.1.1 (§3.1.3.1), rejecting empty `clientId` with `cleanSession=false` (`IDENTIFIER_REJECTED`). In MQTT 5.0, returns the assigned ID via `CONNACK` property `Assigned Client Identifier`. |
| **Dynamic KeepAlive** | ✓ | ✓ | Detects idle disconnects at `1.5×` the client's negotiated KeepAlive interval (rounded up), balancing battery savings with timely LWT firing. |
| **Topic Alias** | — | ✓ | Maps repeated long topic names to short integer aliases (default `64` per connection, advertised via `TOPIC_ALIAS_MAXIMUM`) to reduce bandwidth on cellular/LPWAN links. |
| **Receive Maximum** | — | ✓ | Paces outbound QoS 1/2 deliveries (including session resume) to the client's declared window; excess messages wait until acknowledgments free slots. **Interop note**: default `65535` is intentionally omitted from `CONNACK` per §3.2.2.3.3 to avoid the Eclipse Paho v5 `1.2.5` signed-short bug (`0xFFFF → -1`, `MqttException(32202)`). |
| **Maximum Packet Size** | — | ✓ | Skips outbound packets exceeding the client's declared limit (`estimatedTopicBytes + payloadBytes + 4 > maxPacketSize`), protecting memory-constrained devices. |
| **Will Delay Interval** | — | ✓ | Delays Last Will publication after an abrupt disconnect using `min(Will Delay, Session Expiry)`; reconnecting inside that window cancels the pending Will. |
| **Message Expiry Interval** | — | ✓ | Attaches a TTL to offline-queued, QoS 2, and retained messages (replicated across nodes) so stale commands are dropped instead of delivered late. |
| **Subscription Options (`NL` / `RAP` / `RH` / `SubId`)** | — | ✓ | `No Local` stops self-loopback, `Retain As Published` preserves original `RETAIN` flag, `Retain Handling` (`0`/`1`/`2`) controls retained replay on `SUBSCRIBE`, and `Subscription Identifier` tags matching deliveries. |
| **Property Pass-Through** | — | ✓ | Preserves `User Properties`, `Payload Format Indicator`, `Content Type`, `Response Topic`, and `Correlation Data` end-to-end across local, cross-node, QoS 2, and offline paths. |
| **`DISCONNECT` Reason Codes** | No Will on `DISCONNECT` | ✓ | Handles `0x00` (clean disconnect, discards Will), `0x04` (disconnect with Will), `0x82` (protocol error, e.g. empty publish topic or duplicate `CONNECT`), `0x8B` (server shutting down during drain), and `0x8E` (session taken over). |
| **`UNSUBACK` Per-Topic Reason Codes** | Empty payload | ✓ | Returns one reason code per topic filter in `UNSUBACK` (`0x00` on success). |
| **`PUBCOMP 0x92`** | Standard `PUBCOMP` | ✓ | Replies with `0x92` (`Packet Identifier not found`) when receiving `PUBREL` for an unknown packet ID. |

## 2. Internal Behavior & Session/Will Lifecycle {#mqtt-lifecycle}

When a client connects, takes over an existing `clientId`, or disconnects unexpectedly, JMQX serializes session state transitions to prevent stale disconnect events from wiping a newer session and to ensure Will messages fire at most once:

```mermaid
sequenceDiagram
  participant C1 as "Client A (old socket)"
  participant C2 as "Client A (new socket)"
  participant B as "JMQX Broker"
  C1->>B: "CONNECT (MQTT 5.0, clientId=gw-01, Will Delay=30s)"
  B-->>C1: "CONNACK (TopicAliasMax=64, ReceiveMax omitted=65535)"
  Note over C1,B: "Will saved in RocksDB (cf_will)"
  C2->>B: "CONNECT (same clientId=gw-01)"
  B-->>C1: "DISCONNECT (0x8E Session Taken Over)"
  B-->>C2: "CONNACK (sessionPresent=true/false)"
  Note over B: "C1 cleanup serialized; Will & new session stay intact"
  C2->>B: "DISCONNECT (0x00 Normal)"
  Note over B: "Will discarded cleanly"
```

- **Clean disconnect** (`DISCONNECT` in 3.1.1, or `DISCONNECT 0x00` in 5.0): discards any pending Will record without publishing it.
- **Abnormal disconnect or `DISCONNECT 0x04`**: publishes the Will after `min(Will Delay, Session Expiry)`. Reconnecting before the timer fires cancels the Will.
- **Duplicate `clientId` takeover**: sends MQTT 5.0 `DISCONNECT 0x8E` to the old socket before closing it. Disconnect cleanup is idempotent per connection and only removes session state if the closing connection is still the active owner.
- **Slow-consumer backpressure**: when a subscriber's socket buffer exceeds its high-water mark, QoS 0 messages are dropped and counted (`jmqx_broker_publish_dropped_not_writable`), while QoS 1/2 messages stay in the session queue until the channel becomes writable again.

## 3. Runnable Configuration & Client Examples {#mqtt-examples}

### Broker Protocol Tuning (`config/broker.yaml`)

```yaml title="config/broker.yaml"
jmqx:
  broker:
    maxQos: 2
    readerIdleSeconds: 120
    maxSubscriptionsPerClient: 1000
    maxWillPayloadBytes: 1048576
    publish:
      # Standard MQTT behavior: clients receive their own publishes unless NL=1 is set.
      noLocalEnabled: false
    session:
      # MQTT 3.1.1 cleanSession=0 expiry (7 days); 0 = never expire.
      persistentExpirySeconds: 604800
```

### Register a Delayed Will (MQTT 5.0)

```bash title="mosquitto_sub — persistent session + delayed LWT"
mosquitto_sub -h 127.0.0.1 -p 1883 -i gw-01 -V mqttv5 -c \
  -D connect session-expiry-interval 300 \
  --will-topic 'devices/gw-01/status' \
  --will-payload '{"online":false}' \
  --will-qos 1 --will-retain \
  -D will will-delay-interval 30 \
  -t 'devices/gw-01/cmd'
```

### Publish & Subscribe with Properties, `No Local`, and `$share`

```bash title="mosquitto_sub — shared subscription + No Local"
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-1 -V mqttv5 \
  -t '$share/ingestors/sensors/+/telemetry' \
  --no-local
```

```bash title="mosquitto_pub — MQTT 5.0 properties + expiry"
mosquitto_pub -h 127.0.0.1 -p 1883 -i sensor-01 -V mqttv5 -q 1 \
  -t 'sensors/floor-1/telemetry' \
  -m '{"temp":22.4}' \
  -D publish content-type 'application/json' \
  -D publish payload-format-indicator 1 \
  -D publish message-expiry-interval 60 \
  -D publish user-property traceId abc-123
```

## 4. Key Parameters, Reason Codes & Interoperability Matrix {#mqtt-reference}

### Key Protocol Parameters & Delivery-Loss Metrics

| Key / Metric | Default / Type | Purpose |
| --- | --- | --- |
| `jmqx.broker.maxQos` | `2` | Upper QoS bound advertised in MQTT 5.0 `CONNACK` (`MAXIMUM_QOS` emitted when `< 2`). |
| `jmqx.broker.publish.noLocalEnabled` | `false` | Legacy global self-loopback suppression. Leave `false` for standard MQTT compliance; MQTT 5.0 `NL=1` works regardless. |
| `jmqx.broker.session.persistentExpirySeconds` | `604800` | Default expiry for MQTT 3.1.1 `cleanSession=0` sessions (`0` disables expiry). |
| `jmqx.broker.maxSubscriptionsPerClient` | `1000` | Per-client subscription limit. |
| `jmqx.broker.maxWillPayloadBytes` | `1048576` | Maximum Will payload size (`1 MiB`); oversized Wills reject `CONNECT`. |
| `jmqx.will.persist.enabled` | `true` | Persist registered Wills in RocksDB (`cf_will`). |
| `jmqx_broker_publish_dropped_not_writable` | Gauge | QoS 0 messages dropped because a slow subscriber's socket buffer was full. |
| `jmqx_broker_inflight_abandoned_after_retries` | Gauge | QoS 1/2 messages abandoned after exhausting retry attempts (also logged at `WARNING`). |
| `jmqx_cluster_frames_dropped_slow_peer` | Gauge | Cross-node forwarding frames dropped after per-stripe queue limit (`10000`) is hit. |

### MQTT 5.0 Reason Codes Quick Reference

| Code | Name | Where JMQX Emits It |
| --- | --- | --- |
| `0x00` | Success / Normal Disconnection | Normal `CONNACK`, `SUBACK` (QoS 0), `UNSUBACK`, clean `DISCONNECT`. |
| `0x04` | Disconnect with Will Message | Client-sent `DISCONNECT` asking JMQX to publish the registered Will. |
| `0x82` | Protocol Error | Empty topic name in `PUBLISH`, or a second `CONNECT` on an already-connected socket (connection closed). |
| `0x87` | Not Authorized | `CONNECT` refused when Will topic fails `PUBLISH` ACL (MQTT 3.1.1 returns code `5`), or rejected `PUBLISH`/`SUBSCRIBE`. |
| `0x8B` | Server Shutting Down | Sent to existing MQTT 5.0 clients during graceful drain (`POST /api/v2/node/drain`). |
| `0x8E` | Session Taken Over | Sent to the previous MQTT 5.0 connection when a new connection uses the same `clientId`. |
| `0x8F` | Topic Filter Invalid | Returned in `SUBACK` for malformed topic filters (per MQTT-4.7.3 / 4.8.2) or invalid `$share` sub-filters. |
| `0x92` | Packet Identifier Not Found | Returned in `PUBCOMP` for a `PUBREL` referencing an unknown packet ID. |
| `0x9E` | Shared Subscriptions Not Supported / Invalid Group | Returned in `SUBACK` for an invalid `$share` group name. |

### Third-Party CI Interoperability Matrix

Every client suite below runs continuously in JMQX's GitHub Actions CI (`build-and-test` and `interop-and-containers` jobs):

| Client Library / Tool | Transports & Versions | Verified Capabilities |
| --- | --- | --- |
| **Eclipse Paho MQTT v3 & v5 (`1.2.5`, Java)** | TCP + WebSocket (v3.1.1 & v5.0) | QoS 0/1/2, cross-version v3↔v5, properties pass-through, `noLocal`, `retainAsPublished`, retained replay/clear, `$SYS` isolation, `$share`, offline QoS 1 queue, Last Will, session takeover. |
| **Node.js MQTT.js `5.x`** | TCP + WebSocket (v3.1.1 & v5.0) | MQTT 5.0 TCP QoS 0/1/2 + properties, WS QoS 1 + `userProperties`, MQTT 3.1.1 QoS 1, `$share` balancing, retained replay/clear, `noLocal`, Last Will on abrupt TCP drop. |
| **Mosquitto CLI (`mosquitto_pub` / `mosquitto_sub`)** | TCP (v3.1.1 & v5.0) | MQTT 3.1.1 QoS 1 (including empty `clientId` auto-assignment), MQTT 5.0 QoS 0/1/2, User Properties, retained replay/clear, `$share`, `$SYS` publish protection & wildcard isolation. |

## 5. Known Boundaries & Not-Yet-Supported Features {#mqtt-boundaries}

:::warning[Honest Protocol & Runtime Boundaries]
Review this table before designing security or client assumptions around MQTT 5.0 features that are not yet implemented.
:::

| Area | Current Status | Details & Workaround |
| --- | --- | --- |
| **Enhanced Authentication (`AUTH` packet `0xF0`)** | Not implemented | SCRAM/SASL multi-step `AUTH` exchange is not supported. Use username/password auth over MQTTS/WSS or HTTP/JWT-style token verification via the auth chain. See [Authentication](../features/authentication.md). |
| **mTLS Client-Certificate CN Auth** | Not yet wired | TLS is currently server-side PEM (`certChainFile` / `privateKeyFile` / `privateKeyPassword`). Terminate mTLS at a trusted ingress/proxy if client-certificate identity mapping is required today. |
| **Server Keep Alive Override** | Not applied | JMQX honors the client's negotiated KeepAlive value rather than forcing a broker-wide override in `CONNACK`. |
| **`$SYS/` and `$share/` Client Publish** | Blocked (even for superusers) | Clients cannot publish to topics prefixed with `$SYS/` or `$share/`, preventing spoofing of console `$SYS/dashboard` telemetry. |
| **`$` Topics & Root Wildcards (MQTT-4.7.2-1)** | Excluded by design | Topics starting with `$` (such as `$SYS/...`) never match leading `#` or `+` wildcards. Use explicit filters like `$SYS/#` to subscribe to system topics. |
| **Alpine / `musl` Linux Fat JAR** | Unsupported | The prebuilt fat JAR (`87 MB`) ships RocksDB native libraries for glibc Linux (`amd64`/`arm64`), macOS, and Windows only. Use glibc-based images (official `ghcr.io/lcwseven/jmqx`) or build from source on Alpine/musl. |

:::note[Eclipse Paho v5 `1.2.5` `RECEIVE_MAXIMUM` Quirk]
Eclipse Paho MQTT v5 `1.2.5` decodes `CONNACK` property `0x21` (`Receive Maximum`) as a signed short, turning `65535` (`0xFFFF`) into `-1` and failing every publish with `MqttException(32202)`. Per MQTT 5.0 §3.2.2.3.3, JMQX omits `RECEIVE_MAXIMUM` when set to the default `65535`, preserving full capacity and clean Paho interoperability.
:::
