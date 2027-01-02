---
sidebar_position: 4
title: "Message & QoS"
description: "Understand MQTT QoS 0/1/2 handshakes, BrokerInflightManager timer-wheel retries, Topic Alias compression, MQTT 5.0 metadata properties, and the Request/Response pattern in JMQX."
---

A **Message** carries an application payload, a target topic, a Quality of Service (QoS) level, and optional metadata properties. JMQX enforces broker-wide `maxQos` capping, tracks reliable deliveries with an `O(1)` hashed timer wheel, and preserves MQTT 5.0 properties end to end.

## QoS Levels & `maxQos` Capping

| QoS Level | Guarantee | Handshake Packets | Inflight Persistence | Retry Schedule |
| --- | --- | --- | --- | --- |
| **QoS 0** | At most once (fire-and-forget) | `PUBLISH` | None | None (dropped if socket buffer is unwritable) |
| **QoS 1** | At least once (may duplicate) | `PUBLISH` → `PUBACK` | `cf_qos1` (RocksDB) | `5000ms × 3` retries |
| **QoS 2** | Exactly once (no loss, no duplicate) | `PUBLISH` → `PUBREC` → `PUBREL` → `PUBCOMP` | `cf_qos2` (RocksDB) | `5000ms × 5` retries |

Effective QoS for any delivery is bounded by three values:

```text
effectiveQos = min(publishQos, subscriptionGrantedQos, jmqx.broker.maxQos)
```

In `jmqx-app/src/main/resources/config/broker.yaml`, `jmqx.broker.maxQos` defaults to `2` (supporting QoS 0, 1, and 2). If lowered to `1`, JMQX advertises `Maximum QoS = 1` in MQTT 5.0 `CONNACK` and caps granted QoS on `SUBACK`.

## QoS 1 Delivery Sequence

For QoS 1, the sender retains the message until it receives `PUBACK` with the matching Packet Identifier (`packetId`):

```mermaid
sequenceDiagram
  participant Pub as Publisher
  participant Broker as JMQX Broker (InflightManager)
  participant Sub as Subscriber

  Pub->>Broker: PUBLISH (QoS=1, packetId=101)
  Note over Broker: Route match, ACL, rules & retained
  Broker->>Pub: PUBACK (packetId=101)
  Note over Broker: Persist outbound inflight (cf_qos1)
  Broker->>Sub: PUBLISH (QoS=1, packetId=12, DUP=0)
  Note over Broker: Schedule retry in BrokerTimerWheel (5000ms)
  alt Acked in time
    Sub->>Broker: PUBACK (packetId=12)
    Note over Broker: Clear inflight state & release timer
  else Timeout (up to 3 retries)
    Broker->>Sub: PUBLISH (QoS=1, packetId=12, DUP=1)
    Note over Broker: After 3 retries: abandon & increment<br/>jmqx_broker_inflight_abandoned_after_retries
  end
```

Because a retry can cross with a delayed `PUBACK`, QoS 1 subscribers must tolerate duplicate deliveries and make side effects idempotent.

## QoS 2 Delivery Sequence (incl. `0x92`)

QoS 2 performs a four-step handshake so each message is committed to the application layer exactly once:

```mermaid
sequenceDiagram
  participant Pub as Publisher
  participant Broker as JMQX Broker (InflightManager)
  participant Sub as Subscriber

  Note over Pub,Broker: Inbound QoS 2 (Publisher -> Broker)
  Pub->>Broker: PUBLISH (QoS=2, packetId=201)
  Note over Broker: Store packetId in cf_qos2 (inbound)
  Broker->>Pub: PUBREC (packetId=201)
  Pub->>Broker: PUBREL (packetId=201)
  Note over Broker: Dispatch application publish & remove inbound state
  Broker->>Pub: PUBCOMP (packetId=201)
  Note over Pub,Broker: Unknown packetId on PUBREL in MQTT 5.0<br/>returns PUBCOMP (0x92 Packet Identifier Not Found)

  Note over Broker,Sub: Outbound QoS 2 (Broker -> Subscriber)
  Broker->>Sub: PUBLISH (QoS=2, packetId=44)
  Note over Broker: Persist outbound inflight (cf_qos2), retry 5000ms x 5
  Sub->>Broker: PUBREC (packetId=44)
  Broker->>Sub: PUBREL (packetId=44)
  Sub->>Broker: PUBCOMP (packetId=44)
  Note over Broker: Clear outbound inflight state
```

:::note MQTT 5.0 `PUBCOMP (0x92)` handling
Per MQTT-4.3.3-6, if JMQX receives a `PUBREL` whose `packetId` is not found in inbound QoS 2 state, an MQTT 5.0 client receives `PUBCOMP` with reason code **`0x92` (`Packet Identifier not found`)** instead of `0x00`. This lets the sender detect state mismatch cleanly rather than assuming success.
:::

## `BrokerInflightManager` & Timer-Wheel Retries

`BrokerInflightManager` tracks every unacknowledged QoS 1 and QoS 2 outbound delivery using `BrokerTimerWheel`—an `O(1)` hashed timer wheel that avoids per-message scheduled executor overhead at high fan-out:

- **QoS 1 retry policy**: Retries every **`5000ms`**, up to **`3`** retries (`QOS1_RETRY_INTERVAL_MS = 5000L`, `QOS1_MAX_RETRIES = 3`).
- **QoS 2 retry policy**: Retries every **`5000ms`**, up to **`5`** retries (`QOS2_RETRY_INTERVAL_MS = 5000L`, `QOS2_MAX_RETRIES = 5`).
- **Abandonment & observability**: Once a message exhausts its retry budget without acknowledgement, JMQX removes it from inflight tracking, logs a warning, and increments the delivery-loss gauge exposed to Prometheus as **`jmqx_broker_inflight_abandoned_after_retries`** (registered in Micrometer as `jmqx.broker.inflight.abandoned_after_retries`).
- **Related drop counter**: QoS 0 messages dropped because a subscriber's socket buffer is not writable increment `jmqx_broker_publish_dropped_not_writable` (`jmqx.broker.publish.dropped_not_writable`).

## MQTT 5.0 Metadata Properties

`PublishAndQosProcessor` and `MqttProtocolSupport` validate and forward standard MQTT 5.0 publish properties:

| Property | Default / Limit in JMQX | Behavior |
| --- | --- | --- |
| **Topic Alias** | `64` aliases / connection (`TopicAliasTable`) | Advertised in `CONNACK` (`Topic Alias Maximum = 64`). Replaces long repeated topic strings with a 2-byte integer. Invalid or out-of-range alias triggers `0x94` (`Topic Alias Invalid`) or `0x82` (`Protocol Error`). |
| **Message Expiry Interval** | Client-supplied (seconds); `0` = no expiry | Decremented across offline queueing and retained storage; expired messages are dropped on enqueue, drain, and retained lookup. |
| **Maximum Packet Size** | Negotiated from client `CONNECT` (`0` = no extra client cap) | Prevents JMQX from sending an outbound `PUBLISH` larger than the subscriber declared it can parse. |
| **Payload Format Indicator** | `0` (bytes) or `1` (UTF-8) | Preserved unchanged between publisher and subscriber. |
| **Content Type** | Free-form UTF-8 MIME string (e.g., `application/json`) | Preserved unchanged for schema-aware consumers and rule processing. |
| **User Properties** | Repeated UTF-8 `(key, value)` pairs | Forwarded end-to-end for distributed tracing (`traceparent`), tenant tags, or routing hints. |
| **Subscription Identifier** | Integer `>= 1` | Attached on outbound delivery to identify which client subscription(s) matched. |

## Request / Response Pattern

MQTT 5.0 natively supports asynchronous RPC without hardcoding reply topics into payloads. JMQX preserves both **`Response Topic`** and **`Correlation Data`** untouched end to end:

```mermaid
sequenceDiagram
  participant Req as Requester (Device / App)
  participant Broker as JMQX Broker
  participant Rsp as Responder (Backend Service)

  Req->>Broker: SUBSCRIBE reply/req-client-01
  Req->>Broker: PUBLISH cmd/door/lock<br/>Response Topic: "reply/req-client-01"<br/>Correlation Data: "corr-98f2"
  Broker->>Rsp: Deliver PUBLISH (properties preserved)
  Note over Rsp: Execute command & build reply
  Rsp->>Broker: PUBLISH reply/req-client-01<br/>Correlation Data: "corr-98f2"
  Broker->>Req: Deliver reply (match "corr-98f2")
```

Tips for production Request/Response:

- Use a client-scoped reply topic (such as `reply/<clientId>`) protected by ACL rules so clients cannot eavesdrop on each other's responses.
- Set a short `Message Expiry Interval` (for example, `10`–`30` seconds) on both requests and responses so stale commands are never executed after a disconnect.
- Always generate a unique `Correlation Data` token per in-flight request so concurrent replies can be matched accurately.

## Related Guides

- [Client & Session](client-and-session.md) — `Receive Maximum` pacing and crash-safe offline queue draining.
- [Topic & Subscription](topic-and-subscription.md) — Topic validation, `SubId`, and `No Local` rules.
- [Protocol Support](../introduction/protocol-support.md) — Full MQTT 3.1/3.1.1/5.0 feature matrix.
- [Persistence & Durability](../features/persistence-and-durability.md) — Tuning `cf_qos1`, `cf_qos2`, and `strict`/`balanced`/`memory_first`.
