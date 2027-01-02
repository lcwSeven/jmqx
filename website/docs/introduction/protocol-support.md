---
sidebar_position: 2
title: "MQTT 3.1.1 & 5.0 Protocol Features"
description: "JMQX is fully compatible with MQTT 3.1.1 and supports core MQTT 5.0 features—including reliable delivery, session recovery, flow control, topic aliases, subscription options, property pass-through, and will messages—so device and backend integration stays simple and predictable."
---

JMQX is fully compatible with MQTT 3.1.1 and supports core MQTT 5.0 features—including reliable delivery, session recovery, flow control, topic aliases, subscription options, property pass-through, and will messages—so device and backend integration stays simple and predictable.

## Protocol Capability Matrix {#mqtt-matrix}

The table below summarizes the key protocol features available in JMQX from an application developer's perspective, including version differences and when to use each feature:

| Feature | MQTT 3.1.1 | MQTT 5.0 | What It Does & When to Use It |
| --- | --- | --- | --- |
| QoS 0 / 1 / 2 | ✓ | ✓ | Match reliability to your workload: QoS 0 for telemetry, QoS 1 for commands/state updates, QoS 2 for critical transactions. Cap the global limit with `jmqx.broker.maxQos` (default `2`) |
| Clean Start & Session Expiry | Clean Session | ✓ | Controls whether subscriptions and queued offline messages survive disconnects. MQTT 5.0 supports `0` (clear immediately), a finite number of seconds, or `0xFFFFFFFF` (never expire) |
| Server-Assigned ClientId | ✓ (empty with `cleanSession=true`) | ✓ | Generates a unique ID (`jmqx-<uuid>`) for empty `clientId` when `cleanSession=true` in MQTT 3.1.1 (§3.1.3.1), and returns the assigned ID in `CONNACK` for MQTT 5.0 |
| Dynamic KeepAlive | ✓ | ✓ | Automatically monitors idle connections at 1.5x the negotiated keep-alive interval (rounded up), balancing battery savings with prompt offline detection |
| Topic Alias | — | ✓ | Replaces repeated long topic names with short integer aliases (default limit: 64 per connection) to cut bandwidth on cellular or constrained links |
| Receive Maximum | — | ✓ | Paces outbound QoS 1/2 deliveries to match each client's declared window; excess messages queue automatically and drain as acknowledgments arrive |
| Maximum Packet Size | — | ✓ | Automatically skips outbound packets larger than the client's declared maximum, protecting memory-constrained embedded devices |
| Will Delay Interval | — | ✓ | Delays publishing an offline alert during brief network blips; if the device reconnects before the delay expires, the will is cancelled |
| Message Expiry Interval | — | ✓ | Attaches a TTL to offline and retained messages so reconnecting devices never act on stale commands or outdated readings |
| Subscription Options (NL / RAP / RH / SubId) | — | ✓ | Fine-tune loopback prevention, `retain` flag forwarding, retained delivery on subscribe, and numeric subscription IDs for message dispatching |
| Property Pass-Through | — | ✓ | Preserves `User Properties`, `Payload Format Indicator`, `Content Type`, `Response Topic`, and `Correlation Data` end-to-end for request/response flows and tracing |
| DISCONNECT Reason Code | No will on disconnect | ✓ | Supports `0x04` (disconnect with will) to trigger will delivery intentionally; during planned node drain, JMQX sends `0x8B` (server shutting down) so clients reconnect elsewhere |

## Will Messages & Delayed Publishing {#mqtt-will}

Will messages make it easy to detect unexpected device disconnects. A client registers a will message (topic, payload, QoS, retain flag) during `CONNECT`, and the broker publishes it automatically if the connection drops abruptly. By default, `jmqx.will.persist.enabled=true` saves registered wills to built-in embedded local storage.

- **Clean disconnect**: Sending `DISCONNECT` in MQTT 3.1.1 or reason code `0x00` in MQTT 5.0 signals an intentional offline transition. JMQX discards the will record without publishing it.
- **Abnormal disconnect or `DISCONNECT(0x04)`**: When a `Will Delay Interval` is set, the effective delay is `min(Will Delay, Session Expiry)`. If the client reconnects inside that window, the pending will is cancelled immediately to avoid false alarms.
- **Payload size guard**: Will payloads larger than `jmqx.broker.maxWillPayloadBytes` (default `1 MB`) are rejected during `CONNECT` so a single client cannot exhaust broker memory.

```bash title="bash (mosquitto_sub example: register a delayed will)"
mosquitto_sub -h 127.0.0.1 -p 1883 -i gw-01 -V mqttv5 -c \
  -D connect session-expiry-interval 300 \
  --will-topic 'devices/gw-01/status' \
  --will-payload '{"online":false}' \
  --will-qos 1 --will-retain \
  -D will will-delay-interval 30 \
  -t 'devices/gw-01/cmd'
```

## MQTT 5.0 Subscription Options {#mqtt-subopts}

MQTT 5.0 clients can attach per-subscription options to control exactly how matching messages are delivered:

- **`No Local (NL=1)`**: Suppresses delivery when the publisher and subscriber use the same `clientId`, preventing feedback loops on bidirectional topics. The subscription option is always honoured; the broker-wide switch `jmqx.broker.publish.noLocalEnabled` (default `false`) additionally suppresses loopback for every client — that is not MQTT behaviour, enable it only if you relied on it.
- **`Retain As Published (RAP=1)`**: Keeps the original `retain` flag when forwarding messages. When set to `0`, normal live deliveries force `retain=false` so subscribers can distinguish live updates from stored state.
- **`Retain Handling (RH)`**: `0` = send matching retained messages on every `SUBSCRIBE`; `1` = send only when creating a new subscription; `2` = never send retained messages.
- **`Subscription Identifier`**: Associates a numeric ID with the subscription (persisted with the session) and returns it on matching deliveries so clients can route payloads cleanly.

:::note[Safe Duplicate ClientId Takeover]
MQTT allows only one active connection per `clientId`. When a device reconnects over a flaky network and replaces its previous socket, the late disconnect event from the old connection cannot accidentally clear the new connection's online session or subscriptions.
:::
