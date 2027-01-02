---
sidebar_position: 7
title: "SQL Rule Engine"
description: "Filter, enrich, and transform MQTT messages in real time with JMQX's lock-free, reflection-free SQL Rule Engine featuring multi-topic FROM clauses, lazy JSON parsing, atomic reloads, and isolated micro-batch sinks."
---

The JMQX SQL Rule Engine evaluates incoming MQTT `PUBLISH` packets in-process using a compiled, reflection-free AST and dispatches matching events to isolated asynchronous sinks. It lets you filter anomalies, reshape JSON payloads, and route metadata without deploying an external stream processor for every rule.

## Hot-Path Architecture & Lazy Parsing {#architecture}

When a message is published, the engine reads an immutable `CompiledSnapshot` stored in an `AtomicReference`. Updates swap the snapshot atomically, so publish threads never block on rule CRUD operations:

```mermaid
flowchart LR
    A["MQTT PUBLISH"] --> B{"Any Enabled Rules?"}
    B -->|"No"| Z["Skip Rule Engine (Zero Overhead)"]
    B -->|"Yes"| C["Tier 1: Exact-Topic Hash Table"]
    C --> D["Tier 2: Wildcard Filter Scan"]
    D -->|"No Match"| Z
    D -->|"Filter Matched"| E["RuleEvalContext (Lazy JSON Parse)"]
    E --> F{"WHERE Expression"}
    F -->|"false"| Z
    F -->|"true"| G["SELECT Projection → RuleActionEvent"]
    G --> H["O(1) Offer to Isolated Micro-Batch Sinks"]
```

- **Two-tier topic indexing**: Exact topic filters (without `+` or `#`) are looked up in a hash table in `O(1)`. Wildcard filters live in a compact flat list scanned only when present.
- **Lazy JSON parsing optimization**: `RuleEvalContext` decodes raw payload bytes with Jackson at most once per message, and **only** when a rule references `payload`, `payload.*`, or `SELECT *`. Rules that filter solely on metadata (`topic`, `clientid`, `username`, `qos`, `retain`, `timestamp`, or `user_properties`) skip JSON parsing completely.
- **Non-blocking dispatch**: Matched `RuleActionEvent` records are enqueued with `offer(...)` into each sink's bounded queue so slow webhooks or databases never stall broker EventLoops.

## SQL Syntax & Multi-Topic `FROM` {#syntax}

```sql
SELECT <items>
FROM "<filter1>" [, "<filter2>", ...]
[WHERE <expression>]
```

- **`SELECT`**: Supports `*`, field paths (for example `payload.temp`), expressions, and optional `AS <alias>`. Without `AS`, a field path uses its final segment as the output key (`payload.temp` → `temp`), and an unnamed expression becomes `col_<index>`.
- **`FROM`**: Accepts one or more comma-separated MQTT topic filters (supporting `+` and `#` wildcards). Double-quoted strings are standard; bare identifiers are also accepted by the parser. Multi-topic `FROM` lets a single rule aggregate related streams without duplicating sink connections:

```sql
SELECT clientid, topic, payload.temp AS temp
FROM "sensors/+/data", "factory/line-a/+/telemetry"
WHERE payload.temp > 80
```

- **`WHERE`**: Optional boolean filter expression. When omitted, every message matching a `FROM` filter is projected and dispatched.

## Supported Operators & Parser Limits {#operators-and-limits}

| Category | Supported Syntax | Notes & Edge Cases |
| --- | --- | --- |
| **Logical** | `AND`, `OR`, `NOT` | Short-circuit evaluation for `AND` and `OR`. |
| **Comparison** | `=`, `!=`, `<>`, `>`, `>=`, `<`, `<=` | Numbers compare numerically (`double`); `null` compares less than non-`null`. |
| **Set membership** | `IN (...)`, `NOT IN (...)` | Matches against any evaluated expression in the parenthesized list. |
| **Pattern matching** | `LIKE`, `NOT LIKE` | SQL wildcards `%` (any sequence) and `_` (single char); compiles to cached regex with `DOTALL`. |
| **Null checks** | `IS NULL`, `IS NOT NULL` | Checks whether the evaluated field or expression is `null`. |
| **Arithmetic** | `+`, `-`, `*`, `/` | Unary minus supported. `+` concatenates when either side is a string; division by `0` returns `null`. |
| **Nesting depth limit** | `MAX_DEPTH = 256` | Caps parentheses, `NOT`, unary minus, and function argument nesting to prevent `StackOverflowError`. Deeply nested rules are rejected at compile time (HTTP `400`). |
| **Regex cache** | `MAX_CACHED_PATTERNS = 1024` | Compiled `java.util.regex.Pattern` instances are cached and reused across messages. Malformed regex patterns safely evaluate to `false` (non-match) instead of failing the rule. |

## Built-In Event Context Fields {#context-fields}

| Field | Type | Description | Triggers JSON Parse? |
| --- | --- | --- | --- |
| `clientid` *(or `clientId`)* | `String` | Publishing client identifier. | No |
| `username` | `String` | Authenticated MQTT username (may be `null`). | No |
| `topic` | `String` | Actual MQTT publish topic. | No |
| `qos` | `Integer` | Message QoS level (`0`, `1`, or `2`). | No |
| `retain` | `Boolean` | Whether the MQTT retain flag is set. | No |
| `timestamp` | `Long` | Broker ingestion timestamp in epoch milliseconds. | No |
| `payload` | `Object` / `Array` / `String` | Parsed JSON structure if valid JSON object/array; otherwise UTF-8 string. | Yes |
| `payload.a.b` | Any JSON value | Nested object path or numeric array index (for example, `payload.readings.0`). Missing paths return `null`. | Yes |
| `user_properties` / `headers` | `Map<String, String>` | All MQTT 5 User Properties attached to the `PUBLISH`. | No |
| `user_properties.<key>` / `headers.<key>` | `String` | Specific MQTT 5 User Property lookup by key. | No |

:::tip[Metadata-Only Rules for Ultra-High Throughput]
If you only need to audit QoS 2 traffic, retained messages, or specific MQTT 5 `headers.<key>` tags, omit `payload` and `*` from both `SELECT` and `WHERE`. The engine avoids allocating a Jackson `JsonNode` tree for every packet.
:::

## Built-In Functions {#functions}

All 10 built-in functions execute directly inside the compiled AST without reflection:

| Function | Signature | Return Behavior |
| --- | --- | --- |
| `upper` | `upper(x)` | Uppercases `x` using `Locale.ROOT`; returns `null` if `x` is `null`. |
| `lower` | `lower(x)` | Lowercases `x` using `Locale.ROOT`; returns `null` if `x` is `null`. |
| `trim` | `trim(x)` | Strips leading and trailing whitespace; returns `null` if `x` is `null`. |
| `strlen` | `strlen(x)` | Returns character length as `long`, or `0` if `x` is `null`. |
| `coalesce` | `coalesce(a, b, ...)` | Returns the first non-`null` argument, or `null` if all are `null`. |
| `abs` | `abs(n)` | Absolute numeric value as `double`, or `null` if non-numeric. |
| `round` | `round(n [, digits])` | Rounds to nearest integer (`long`) with 1 arg, or to `digits` decimals (`double`) with 2 args. |
| `concat` | `concat(a, b, ...)` | Concatenates all non-`null` arguments into a single `String`. |
| `regex_match` | `regex_match(text, pattern)` | Partial regex match (`Matcher.find()`) using the cached pattern table; returns `false` on `null` or malformed regex. |
| `json_encode` | `json_encode(x)` | Serializes any value, map, or list to a JSON string; returns `null` on failure. |

## Real-World IoT SQL Recipes {#recipes}

### 1. Multi-Topic High-Temperature Alert with Normalization

```sql
SELECT
  clientid,
  topic,
  round(payload.temp, 1) AS temp_c,
  coalesce(payload.unit, 'C') AS unit,
  upper(coalesce(payload.zone, 'unknown')) AS zone
FROM "sensors/+/data", "hvac/+/telemetry"
WHERE payload.temp > 80 AND payload.status != 'maintenance'
```

### 2. Metadata-Only Audit (Zero JSON Parsing)

```sql
SELECT clientid, username, topic, qos, retain, timestamp
FROM "commands/#"
WHERE qos >= 1 AND retain = false
```

### 3. MQTT 5 User Property Routing & Device Pattern Match

```sql
SELECT
  clientid,
  headers.tenant AS tenant,
  concat(headers.tenant, ':', clientid) AS route_key,
  json_encode(payload.metrics) AS metrics_json
FROM "edge/+/events"
WHERE headers.env IN ('prod', 'staging')
  AND regex_match(topic, '^edge/gw-[0-9]+/events$')
  AND payload.error IS NOT NULL
```

### 4. Battery Drain Threshold with Arithmetic & `abs`

```sql
SELECT
  clientid,
  round(payload.voltage_drop, 2) AS drop_v,
  round(payload.delta_c * 1.8 + 32, 1) AS delta_f
FROM "fleet/+/battery"
WHERE abs(payload.voltage_drop) >= 0.45
  AND clientid NOT LIKE 'sim-%'
```

## Rule Lifecycle, REST API & Precedence {#lifecycle}

Rules can be managed declaratively in YAML, dynamically through the admin console, or programmatically via the REST API v2:

### Declarative Configuration (`config/rules.yaml`)

Point to an external file at startup with `-Djmqx.rules.file=/path/to/rules.yaml` (classpath `config/rules.yaml` is always read first):

```yaml title="config/rules.yaml"
jmqx:
  rules:
    enabled: true
    definitions:
      - id: high_temp_alert
        sql: SELECT clientid, topic, payload.temp AS temp FROM "sensors/+/data" WHERE payload.temp > 80
        enabled: true
        sinks:
          - id: s1
            type: republish
            topic: alerts/${clientid}
            qos: 1
            retain: false
```

### Dynamic Management via REST API v2

```bash
# List active rules and per-rule/per-sink metrics
curl -u admin:"$ADMIN_PASSWORD" http://127.0.0.1:18081/api/v2/rules

# Create or update a rule (validated before swapping or replicating)
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/rules \
  -H 'Content-Type: application/json' \
  -d '{
    "id": "high_temp_alert",
    "sql": "SELECT clientid, topic, payload.temp AS temp FROM \"sensors/+/data\" WHERE payload.temp > 80",
    "enabled": true,
    "sinks": [
      { "id": "s1", "type": "log" }
    ]
  }'

# Delete a rule
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/rules/high_temp_alert
```

:::important[Atomic Validation & Override Precedence]
- **Compile-before-swap safety**: Bulk replacement (`replaceRules`) compiles every rule before mutating the active map, and `POST /api/v2/rules` parses SQL via `RuleSqlParser.parse(...)` before allocating live sinks or replicating across the cluster. A single invalid SQL expression returns HTTP `400` (`{"error":"invalid sql","message":"..."}`) and leaves existing rules untouched.
- **Precedence rule**: Rules persisted via the Admin Console or `/api/v2/rules` (stored in RocksDB column family `cf_admin`) **override** declarative defaults from `config/rules.yaml` or `-Djmqx.rules.file` that share the same `id`. At startup, `DeclarativeRuleLoader` skips any declarative rule whose `id` is already present in `cf_admin`.
:::

## Operations & Next Steps {#operations}

- **Monitor rule execution**: `GET /api/v2/rules` reports `evaluated`, `matched`, and `failed` counters per rule alongside per-sink delivery metrics. See [Observability & Admin Console](../deployment-and-ops/observability-and-tracing.md).
- **Cluster replication**: In clustered deployments, rule upserts and deletes submitted via `/api/v2/rules` replicate automatically across nodes. See [Cluster Topology](../domain-model/cluster-topology.md).
- **Configure sinks & bridges**: Continue to [Data Integration](./data-integration.md) for all built-in sinks and the outbound message bridge, or [SPI Plugins](./spi-plugins.md) to write custom sinks in Java.
- **Full REST & config docs**: Browse the interactive [REST API Reference](/api) and [Configuration Reference](../best-practices/configuration-reference.md).
