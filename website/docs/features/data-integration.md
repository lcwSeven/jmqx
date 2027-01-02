---
sidebar_position: 8
title: "Data Integration"
description: "Choose between SQL Rule Sinks and the Outbound Message Bridge, configure isolated micro-batch delivery for Republish, Kafka, JDBC, Webhook, and Log sinks, and integrate RocketMQ or MySQL pipelines."
---

JMQX provides two complementary outbound data pipelines: **SQL Rule Sinks** for filtered, transformed, dynamically managed streams, and the **Message Bridge** (`config/bridge.yaml`) for high-volume, static topic forwarding.

## Decision Matrix: SQL Rule Sinks vs Message Bridge {#decision-matrix}

Use this table to pick the right integration mechanism before wiring downstream systems:

| Dimension | SQL Rule Sinks (`rules.yaml` / `/api/v2/rules`) | Message Bridge (`config/bridge.yaml`) |
| --- | --- | --- |
| **Filtering & Transformation** | Full SQL `SELECT`, `FROM` (multi-topic), `WHERE`, field projection, aliases, and 10 built-in functions | Topic-filter matching only (`topicFilters` / `<type>.sourceTopicFilters`); forwards raw payload |
| **Hot Reload / Management** | Dynamic CRUD via Admin Console and `POST`/`DELETE /api/v2/rules` (persisted in RocksDB `cf_admin`, cluster-replicated) | Declarative config (`config/bridge.yaml`) with reloadable bridge wiring |
| **Supported Targets** | `republish`, `kafka`, `jdbc` (MySQL/PostgreSQL), `webhook`, `log`, plus custom `RuleSinkPlugin` SPIs | `kafka`, `rocketmq`, `mysql`, plus custom `MessageBridgePlugin` SPIs |
| **Buffering & Retries** | Per-sink bounded queue (`8192`), virtual-thread micro-batching (`128` / `50` ms), `2` retries (`20` ms / `40` ms backoff), dead-letter metrics | Shared bounded async pool (`queueCapacity=10000`, `workerCount=1`); drops with warning log when full; no built-in retry queue |
| **Output Payload Shape** | Projected `RuleActionEvent` (`data` map or webhook JSON array) | Raw MQTT envelope (`clientId`, `topic`, `payload` bytes, `qos`, `retain`, `publishedAt`) |
| **When to Pick** | Alerts, conditional routing, schema flattening, multi-sink fan-out, PostgreSQL/HTTP webhooks, runtime changes | Bulk firehose archiving of raw messages into Kafka, RocketMQ, or a single MySQL table with `autoCreateTable` |

## Isolated Micro-Batch Sink Architecture {#sink-architecture}

Every built-in rule sink—and every custom SPI rule sink via `SpiRuleSinkAdapter`—extends `AbstractBatchedRuleSink`. Each sink owns its own bounded queue and virtual-thread worker so one sluggish downstream cannot back up other sinks or stall Netty EventLoops:

```mermaid
flowchart LR
    A["Matched RuleActionEvent"] --> B["Bounded ArrayBlockingQueue (queueCapacity = 8192)"]
    B -->|"Queue Full"| D["Increment dropped"]
    B --> C["Virtual Thread: jmqx-rule-sink-<type>-<id>"]
    C --> E["Collect Micro-Batch (maxBatchSize = 128 or maxLingerMs = 50 ms)"]
    E --> F["writeBatch(batch)"]
    F -->|"Success"| M1["Increment delivered"]
    F -->|"Failure (attempt <= maxRetries)"| R["Backoff Sleep (20 ms, then 40 ms) + retried++"]
    R --> F
    F -->|"Retries Exhausted"| M2["Increment deadLetter + Warning Log"]
```

| Default Constant | Value | Meaning |
| --- | --- | --- |
| `DEFAULT_QUEUE_CAPACITY` | `8192` | Per-sink bounded queue length before new events increment `dropped`. |
| `DEFAULT_MAX_BATCH_SIZE` | `128` | Maximum events drained per `writeBatch` call. |
| `DEFAULT_MAX_LINGER_MS` | `50` | Maximum wait for the first queued event before waking/polling. |
| `DEFAULT_MAX_RETRIES` | `2` | Retries after failure with exponential backoff `20 ms × 2^attempt` (`20 ms`, `40 ms`). (`log` sink uses `0`.) |
| **Tracked Metrics** | `enqueued`, `delivered`, `dropped`, `deadLetter`, `retried` | Exposed per sink via `GET /api/v2/rules`. |

## Built-In SQL Rule Sinks {#rule-sinks}

Configure sinks inside `jmqx.rules.definitions[].sinks` in `config/rules.yaml` or submit them as JSON to `POST /api/v2/rules`.

### 1. Republish Sink (`republish`) {#sink-republish}

Re-injects matched events back into the broker under a dynamic topic template supporting `${topic}`, `${clientid}` (or `${clientId}`), `${ruleid}` (or `${ruleId}`), and any projected `${<field>}`.

```yaml title="config/rules.yaml (republish)"
sinks:
  - id: s_repub
    type: republish
    topic: alerts/${clientid}
    qos: 1
    retain: false
```

- **Payload encoding**: If the projected `data` map has a single key `payload` whose value is a `String` or `byte[]`, those raw bytes are published directly; otherwise `data` is serialized as JSON.
- **Built-in loop guard**: `publishRuleRepublish` publishes internally under source `$rule` with `evaluateRules = false`. Republished messages are routed to subscribers normally, **without re-entering the rule engine**, preventing infinite feedback loops even if the destination topic overlaps a rule's `FROM` filter.

### 2. Kafka Sink (`kafka`) {#sink-kafka}

Uses an internal `KafkaProducer` with `LINGER_MS = 10`, `BATCH_SIZE = 65536`, and `10` s send confirmation timeout per batch. Supports dynamic topic templates (`${topic}`, `${clientid}`, `${ruleid}`, `${<field>}`).

```yaml title="config/rules.yaml (kafka)"
sinks:
  - id: s_kafka
    type: kafka
    bootstrapServers: 127.0.0.1:9092
    topic: jmqx-alerts-${clientid}
    keyField: clientid          # clientid, topic, ruleid, or any projected field
    acks: "1"                   # Default: "1"
    compressionType: lz4        # Default: "lz4"
```

### 3. JDBC Sink (`jdbc` — MySQL & PostgreSQL) {#sink-jdbc}

Writes batches transactionally via HikariCP and `PreparedStatement.addBatch()` / `executeBatch()` with automatic rollback on failure. Supports special `paramFields` tokens: `_json` (entire projected `data` map serialized as JSON), `clientid`, `topic`, `ruleid`, plus any projected field name (nested `Map` or `List` values auto-serialize to JSON).

```yaml title="config/rules.yaml (jdbc — MySQL)"
sinks:
  - id: s_mysql
    type: jdbc
    jdbcUrl: jdbc:mysql://127.0.0.1:3306/jmqx
    username: root
    password: ""
    sql: INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)
    paramFields: [clientid, temp, _json]
    maxPoolSize: 4              # Default: 4
```

```yaml title="config/rules.yaml (jdbc — PostgreSQL)"
sinks:
  - id: s_pg
    type: jdbc
    jdbcUrl: jdbc:postgresql://127.0.0.1:5432/jmqx
    username: postgres
    password: ""
    sql: INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?::jsonb)
    paramFields: [clientid, temp, _json]
    maxPoolSize: 4
```

### 4. Webhook Sink (`webhook`) {#sink-webhook}

Reuses an `OkHttpClient` connection pool and sends HTTP `POST` requests with `Content-Type: application/json; charset=utf-8` (minimum effective timeout is clamped to `200` ms). Non-`2xx` HTTP responses trigger retries and eventual dead-letter accounting.

```yaml title="config/rules.yaml (webhook)"
sinks:
  - id: s_hook
    type: webhook
    url: http://127.0.0.1:9000/hook
    timeoutMs: 3000             # Default: 3000
    headers:
      Authorization: "Bearer replace-me"
      X-Source: "jmqx"
```

Every request body is a **JSON array** of serialized `RuleActionEvent` records:

```json title="Webhook HTTP POST payload schema (List<RuleActionEvent>)"
[
  {
    "ruleId": "high_temp_alert",
    "sourceTopic": "sensors/dev-01/data",
    "clientId": "dev-01",
    "data": {
      "clientid": "dev-01",
      "topic": "sensors/dev-01/data",
      "temp": 84.5
    },
    "matchedAtMs": 1767360218450
  }
]
```

| Field | Type | Description |
| --- | --- | --- |
| `ruleId` | `string` | Unique identifier of the rule that matched. |
| `sourceTopic` | `string` | Original MQTT topic on which the message arrived. |
| `clientId` | `string` | Client identifier of the publisher. |
| `data` | `object` | Projected key-value map produced by the rule's `SELECT` clause. |
| `matchedAtMs` | `number` | Ingestion timestamp in Unix epoch milliseconds. |

### 5. Log Sink (`log`) {#sink-log}

Emits matched events to the broker logger at `INFO` level with prefix `[RULE][LOG]`. Ideal for debugging rules without external dependencies (`maxRetries = 0`).

```yaml title="config/rules.yaml (log)"
sinks:
  - id: s_log
    type: log
```

## Outbound Message Bridge (`config/bridge.yaml`) {#message-bridge}

For high-throughput raw message forwarding without SQL evaluation, enable the outbound bridge pipeline in `config/bridge.yaml`:

```yaml title="config/bridge.yaml"
# Outbound message bridge settings.
jmqx:
  bridge:
    # Enable or disable bridge pipeline globally.
    enabled: false
    # Enabled targets: kafka, rocketmq, mysql.
    types: kafka,rocketmq,mysql
    # Source MQTT topic filters. Empty means all non-dashboard topics.
    topicFilters: ""
    # Async bridge worker pipeline.
    async:
      enabled: true
      queueCapacity: 10000
      workerCount: 1
    # Kafka sink.
    kafka:
      bootstrapServers: 127.0.0.1:9092
      topic: jmqx-messages
      sourceTopicFilters: ""
      acks: "1"
      clientId: jmqx-bridge
      compressionType: none
    # RocketMQ sink.
    rocketmq:
      nameServer: 127.0.0.1:9876
      producerGroup: jmqx-bridge-group
      topic: JMQX_MESSAGES
      sourceTopicFilters: ""
      syncSend: false
      timeoutMs: 3000
    # MySQL sink.
    mysql:
      driver: ""
      url: jdbc:mysql://127.0.0.1:3306/jmqx
      user: root
      password: ""
      table: jmqx_bridge_message
      sourceTopicFilters: ""
      autoCreateTable: true
      pool:
        minIdle: 1
        maxSize: 8
        connectionTimeoutMs: 3000
        idleTimeoutMs: 60000
        maxLifetimeMs: 600000
```

| Section | Notable Behavior & Defaults |
| --- | --- |
| `topicFilters` | Global comma-separated MQTT filters; empty string matches all non-dashboard topics. Each target can override via `<type>.sourceTopicFilters`. |
| `async.*` | Runs forwarding on a fixed pool backed by an `ArrayBlockingQueue` (`queueCapacity` min `1024`, default `10000`; `workerCount` min `1`). When full, drops new messages with `[BRIDGE] async queue is full, drop message topic=...`. |
| `kafka.*` | Raw Kafka producer (`acks: "1"`, `compressionType: none` by default—set `lz4` or `snappy` for high throughput). |
| `rocketmq.*` | Uses `DefaultMQProducer` with `syncSend: false` and `timeoutMs: 3000` by default. |
| `mysql.*` | Uses HikariCP (`minIdle: 1`, `maxSize: 8`, `connectionTimeoutMs: 3000`, `idleTimeoutMs: 60000`, `maxLifetimeMs: 600000`). When `autoCreateTable: true`, automatically creates `jmqx_bridge_message` with columns `(id, client_id, topic, payload, qos, retain, published_at)`. |

## Operations & Troubleshooting {#operations}

- **Inspect sink health**: Run `GET /api/v2/rules` to read live `enqueued`, `delivered`, `dropped`, `deadLetter`, and `retried` counts per sink. Rising `dropped` means downstream latency exceeds drain rate; rising `deadLetter` indicates persistent HTTP `4xx`/`5xx`, SQL schema mismatches, or unreachable brokers.
- **Avoid double-forwarding**: Do not mirror the same topic in both `bridge.yaml` and a `kafka`/`jdbc` rule sink unless intentional.
- **Webhook batch idempotency**: Because a timed-out HTTP response can trigger retries (`20 ms` / `40 ms`), keep webhook consumers idempotent (for example, deduplicate on `ruleId + clientId + sourceTopic + matchedAtMs`).
- **Related docs**: See [SQL Rule Engine](./rule-engine.md) for SQL syntax, [SPI Plugins](./spi-plugins.md) to add custom sinks or bridges in Java, [Observability & Admin Console](../deployment-and-ops/observability-and-console.md), [Configuration Reference](../best-practices/configuration-reference.md), and the [REST API Reference](/api).
