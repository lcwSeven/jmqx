---
sidebar_position: 3
title: "Topic & Subscription"
description: "Master MQTT topic grammar, validation reason codes, wildcard matching, $SYS/ and $share/ isolation, MQTT 5.0 subscription options, and topic design best practices in JMQX."
---

A **Topic** is a UTF-8 hierarchical string that decouples publishers from subscribers. A **Subscription** binds a topic filter (optionally containing wildcards) and delivery options to a client's session.

This page covers JMQX's topic validation rules, wildcard semantics, system/shared namespace isolation, MQTT 5.0 subscription options, and practical schema design patterns.

## What is a Topic & Wildcard?

Think of an MQTT topic like a **folder path** on your computer—for example, `factory/shanghai/line-1/temp`. Publishers drop messages into a specific path, and subscribers listen to either one exact path or a pattern using wildcards:

- **`+` (single-level wildcard)** matches **one** folder segment: `factory/+/line-1/temp` matches `factory/shanghai/line-1/temp` and `factory/beijing/line-1/temp`, but not `factory/shanghai/area-a/line-1/temp`.
- **`#` (multi-level wildcard)** matches **all remaining** folder segments at the end of a filter: `factory/shanghai/#` matches every reading under the Shanghai plant.

<DocDiagram name="topic-wildcards" />

## Topic Grammar & Validation Error Codes

Topics use `/` as the level separator (for example, `factory/shanghai/line-1/temp`). Topic names and filters are case-sensitive, may contain UTF-8 characters, and must **not** contain the null character (`U+0000`).

JMQX rejects invalid topics and filters with specification-compliant MQTT 5.0 reason codes:

| Operation | Invalid Input Example | JMQX Response / Action |
| --- | --- | --- |
| `PUBLISH` | Empty topic name `""` | `DISCONNECT (0x82 Protocol Error)` |
| `PUBLISH` | Contains wildcards (`+` or `#`) or `U+0000` | Rejected per MQTT protocol error (`0x82` / channel close) |
| `PUBLISH` / `WILL` | Starts with `$SYS/` or `$share/` | **Forbidden for all clients, including superusers** (`AclDecision.DENY`; Will rejected during `CONNECT`) |
| `SUBSCRIBE` | Invalid filter syntax (e.g., `""`, `a/# /b`, `a/b+`, `U+0000`) | `SUBACK (0x8F Topic Filter Invalid)` |
| `SUBSCRIBE` | Invalid `$share/{group}/{filter}` format or empty `{group}` / `{filter}` | `SUBACK (0x9E Shared Subscriptions Not Supported)` or `0x8F` (invalid underlying filter) |
| `SUBSCRIBE` | Exceeds `jmqx.broker.maxSubscriptionsPerClient` (`1000`) | Subscription rejected and logged |

:::note Exact filter validation rules
- Single-level wildcard `+` must occupy an **entire** topic level (`a/+/c` is valid; `a/b+c` is invalid).
- Multi-level wildcard `#` must be the **last** character and occupy an entire level (`a/#` or `#` is valid; `a/#/c` and `a/b#` are invalid).
- Leading and trailing slashes create empty levels: `/a/b` has three levels (`""`, `"a"`, `"b"`), so it differs from `a/b`.
:::

## Wildcard Matching Table

JMQX supports both single-level (`+`) and multi-level (`#`) wildcards:

| Topic Filter | Published Topic | Matches? | Reason |
| --- | --- | --- | --- |
| `sport/tennis/player1` | `sport/tennis/player1` | Yes | Exact match |
| `sport/tennis/+` | `sport/tennis/player1` | Yes | `+` matches one level |
| `sport/tennis/+` | `sport/tennis/player1/ranking` | No | `+` matches exactly one level |
| `sport/tennis/+` | `sport/tennis/` | Yes | `+` matches an empty level |
| `sport/tennis/#` | `sport/tennis` | Yes | `#` matches parent level too |
| `sport/tennis/#` | `sport/tennis/player1/ranking` | Yes | `#` matches multiple levels |
| `+/+` | `/finance` | Yes | First `+` matches empty level `""` |
| `/+` | `/finance` | Yes | Leading `/` matches leading `/` |
| `+` | `/finance` | No | Two levels vs. one |
| `#` | `factory/line1/temp` | Yes | Root `#` matches non-`$` topics |
| `#` | `$SYS/brokers/stats` | **No** | Root `#` never matches `$`-prefixed topics (MQTT-4.7.2-1) |
| `+/brokers/stats` | `$SYS/brokers/stats` | **No** | Root `+` never matches `$`-prefixed topics (MQTT-4.7.2-1) |
| `$SYS/#` | `$SYS/brokers/stats` | Yes | Explicit `$SYS/` prefix required (still subject to ACL) |

## `$SYS/` and `$share/` Namespace Isolation

Topics starting with `$` are reserved for broker-internal semantics and strictly isolated:

- **Wildcard barrier (MQTT-4.7.2-1)**: Root-level `#` and `+` filters **never** match `$`-prefixed topics such as `$SYS/` or `$share/`. A subscriber must explicitly begin its filter with `$SYS/...` to observe broker telemetry.
- **Publish prohibition**: Clients—**even superusers**—are blocked from publishing to `$SYS/` or `$share/` (`MqttProtocolSupport.isClientPublishForbidden`). Attempting to configure a `$SYS/` or `$share/` Will topic is likewise refused during `CONNECT`.
- **Dashboard feed scoping**: The admin console's live-data connection connects as `admin-<random>` and is restricted to subscribing beneath `$SYS/dashboard/`; it never publishes.
- **Shared subscription namespace**: `$share/{group}/{filter}` distributes matching messages across members of `{group}` instead of fanning out to every subscriber. See [Shared Subscriptions](../features/shared-subscriptions.md) for load-balancing modes, `maxSubscribersPerGroup` (`1000`), and slow-consumer eviction (`slowConsumerStrikeThreshold: 3`).

## MQTT 5.0 Subscription Options

`SubscriptionProcessor` parses and stores all four MQTT 5.0 subscription options per subscription entry:

| Option | Values | Behavior in JMQX |
| --- | --- | --- |
| **No Local (`NL`)** | `0` / `1` | When `NL=1`, the broker never delivers a client's own `PUBLISH` back to that subscription. **Always honored** in MQTT 5.0 regardless of `noLocalEnabled`. |
| **Retain As Published (`RAP`)** | `0` / `1` | When `RAP=1`, outbound messages preserve the original `RETAIN` flag instead of clearing it to `0` on non-retained deliveries. |
| **Retain Handling (`RH`)** | `0` / `1` / `2` | `0`: send retained messages on every `SUBSCRIBE` (default). `1`: send retained messages **only** if the subscription does not already exist. `2`: never send retained messages on `SUBSCRIBE`. |
| **Subscription Identifier (`SubId`)** | Var-byte int `>= 1` | Echoed back inside matching outbound `PUBLISH` properties so clients can dispatch messages without re-running topic regexes. |

### `noLocalEnabled` vs. MQTT 5.0 `No Local`

In `jmqx-app/src/main/resources/config/broker.yaml`:

```yaml
jmqx:
  broker:
    # Broker-wide loopback suppression (default: false).
    publish:
      noLocalEnabled: false
    # Maximum topic subscriptions per client (default: 1000).
    maxSubscriptionsPerClient: 1000
```

- When `noLocalEnabled: false` (**default**, standard MQTT): MQTT 3.1.1 clients and MQTT 5.0 subscriptions with `NL=0` receive their own publications. MQTT 5.0 subscriptions with `NL=1` are suppressed.
- When `noLocalEnabled: true`: JMQX enforces broker-wide loopback suppression for **all** clients and protocols, overriding `NL=0` and MQTT 3.1.1 behavior. Only enable this if legacy clients depend on global loopback suppression.

## Topic Design Patterns & Anti-Patterns

### Recommended Patterns

- **Include tenant/site/device hierarchy from coarse to fine**: `tenant/{tenantId}/site/{siteId}/device/{deviceId}/telemetry` enables clean ACL templates and efficient prefix subscriptions.
- **Separate telemetry from commands**: Use `devices/{id}/telemetry` (uplink) and `devices/{id}/cmd` (downlink) so publish/subscribe ACL rules stay minimal and unambiguous.
- **Use `$share/` for backend worker pools**: Instead of letting one service subscribe to `telemetry/#`, run a pool subscribing to `$share/ingestors/tenant/+/+/telemetry` for horizontal consumer scaling.
- **Keep levels shallow and consistent**: 4–7 levels typically balance readability, ACL precision, and route-trie memory.

### Anti-Patterns to Avoid

- **Leading slash without purpose**: `/factory/line1/temp` wastes an empty root segment and breaks subscribers expecting `factory/line1/temp`.
- **Putting high-cardinality timestamps or payload values in topics**: `sensor/2027-01-02T13:20:01Z/temp/23.4` explodes the route trie and defeats retained message replacement. Put dynamic values in the JSON/Protobuf payload instead.
- **Using `#` across large fleets**: A single backend client subscribing to `#` becomes a hotspot bottleneck; prefer scoped filters and `$share/` groups.
- **Hitting `maxSubscriptionsPerClient`**: Subscribing individually to thousands of leaf topics (`device/1`, `device/2`, ..., `device/2000`) fails once a client crosses `1000` entries. Consolidate with wildcards (`device/+`) or shard devices across multiple worker sessions.

## Related Guides

- [Shared Subscriptions](../features/shared-subscriptions.md) — Load balancing, limits, and slow-consumer eviction for `$share/{group}/{filter}`.
- [Retained & Will](../features/retained-and-will.md) — How `RH=0/1/2` interacts with retained storage.
- [Authorization (ACL)](../features/authorization.md) — Restricting who can publish/subscribe to specific topic patterns.
- [Message & QoS](message-and-qos.md) — How matched subscriptions receive QoS-capped messages and `SubId` properties.
