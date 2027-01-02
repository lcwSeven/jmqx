---
sidebar_position: 1
title: "Topics, Shared Subscriptions & Retained Messages"
description: "Learn how MQTT topics and wildcards work, distribute message load across backend consumers with shared subscriptions, and use retained messages so newly connected clients immediately see the latest state."
---

Learn how MQTT topics and wildcards work, distribute message load across backend consumers with shared subscriptions, and use retained messages so newly connected clients immediately see the latest state.

## Topic Structure & Wildcards (`+`, `#`) {#route-two-tier}

MQTT topics are case-sensitive UTF-8 hierarchies separated by forward slashes (`/`). Publishers always send to exact topic names without wildcards, while subscribers can match multiple topics using `+` or `#`:

| Wildcard | Meaning | Example Filter | Matching Behavior |
| --- | --- | --- | --- |
| None (exact topic) | Matches only the exact topic name | `factory/line1/temp` | Matches `factory/line1/temp`; does not match `factory/line1/humidity` |
| `+` (single-level) | Matches any **single** hierarchy level | `factory/+/temp` | Matches `factory/line1/temp` and `factory/line2/temp`; does not match `factory/line1/a/temp` |
| `#` (multi-level) | Matches the current level and **all** sub-levels; must appear last | `factory/line1/#` | Matches `factory/line1`, `factory/line1/temp`, and `factory/line1/a/b` |

Standard subscriptions use fan-out semantics: every matching subscriber receives its own copy of each published message. By default, each client may hold up to `1000` subscriptions (`jmqx.broker.maxSubscriptionsPerClient`).

## Practical Topic Design Tips {#route-zerocopy}

A clean topic hierarchy keeps authorization simple and prevents routing bottlenecks as your fleet grows:

- **Go from coarse to specific**: Structure topics like `{tenant}/{region}/{deviceId}/{messageType}` (for example, `prod/east/gw-1024/telemetry`) so ACL rules and wildcard filters stay concise.
- **Avoid leading slashes**: `/devices/01` creates an extra empty root level that is easy to confuse with `devices/01`.
- **Skip overly broad `#` subscriptions at high volume**: Subscribe to narrow prefixes (such as `prod/east/+/telemetry`) instead of having a single consumer pull every message on `#`.
- **Separate uplink and downlink topics**: Put device reports under `devices/{id}/state` and server commands under `devices/{id}/cmd` so you can apply distinct permissions and QoS levels.
- **Keep dynamic values out of topic names**: Never embed timestamps or random request IDs inside topics; put them in the payload or MQTT 5.0 `User Properties` instead.

## Load Balancing with Shared Subscriptions (`$share/{group}/{topic}`) {#route-shared}

With standard subscriptions, running multiple copies of a backend service causes every instance to process duplicate messages. Shared subscriptions (`$share/{group}/{topicFilter}`) distribute matching messages across all members of a named group in round-robin order so each message goes to **one** consumer in the group.

- **Independent groups**: Separate groups such as `$share/db-writers/sensors/+/data` and `$share/alerts/sensors/+/data` each receive the full stream while load-balancing internally among their own workers.
- **Group size limit**: Set `jmqx.shared.maxSubscribersPerGroup` (default `1000`) to cap the number of members in any single shared group.
- **Slow-consumer protection**: If a consumer repeatedly becomes unwritable due to backpressure and hits `jmqx.shared.slowConsumerStrikeThreshold` (default `3`), it is automatically removed from active dispatch so it cannot stall the rest of the group.

```bash title="bash (run two backend workers in one shared group)"
# Worker A
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-a -t '$share/workers/sensors/+/data' -v

# Worker B
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-b -t '$share/workers/sensors/+/data' -v
```

## Retained Messages & Capacity Limits {#route-retained}

When a message is published with `retain=true`, JMQX stores the latest message for that topic. Any new client that later subscribes to a matching filter (unless MQTT 5.0 sets `RH=2`) immediately receives that stored state without waiting for the next publish.

- **Typical uses**: Device online/offline status, target firmware version, and latest configuration snapshots.
- **Clearing a retained message**: Publish an empty payload to the same topic with `retain=true`.
- **Automatic expiry**: Retained messages carrying an MQTT 5.0 `Message Expiry Interval` are automatically cleared once expired and will no longer be sent to new subscribers.

| Config Key | Default | Description |
| --- | --- | --- |
| `jmqx.retained.enabled` | `true` | Enable or disable retained messages globally |
| `jmqx.retained.maxEntries` | `100000` | Maximum number of retained messages kept |
| `jmqx.retained.maxBytes` | `268435456` (256 MB) | Maximum total bytes used by retained messages |
| `jmqx.retained.maxPayloadBytes` | `1048576` (1 MB) | Maximum payload size allowed for a single retained message |
| `jmqx.retained.overflowStrategy` | `evict_lru` | Action when limits are reached: `evict_lru` (evict least-recently used) or `reject_new` (reject incoming writes) |
