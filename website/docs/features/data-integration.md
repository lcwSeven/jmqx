---
sidebar_position: 4
title: "Data Integration Sinks & Message Bridging"
description: "Matched rule outputs are placed in an isolated buffer per sink and sent asynchronously in batches. Even if an external database, Kafka cluster, or HTTP webhook slows down or experiences a brief outage, live MQTT messaging continues unaffected."
---

Matched rule outputs are placed in an isolated buffer per sink and sent asynchronously in batches. Even if an external database, Kafka cluster, or HTTP webhook slows down or experiences a brief outage, live MQTT messaging continues unaffected.

## Asynchronous Buffering & Batch Delivery {#sink-arch}

Each rule sink runs independently. A single rule can fan out to multiple sinks (for example, both Kafka and an HTTP webhook), and a slow downstream target only affects its own buffer without slowing down other sinks or MQTT publishers.

| Default Parameter | Value | Description |
| --- | --- | --- |
| `queueCapacity` | `8192` | Independent buffer size per sink; when full, new events are dropped without blocking MQTT traffic and counted in `dropped` |
| `maxBatchSize` | `128` | Maximum number of records sent per asynchronous batch |
| `maxLingerMs` | `50 ms` | Maximum wait time before flushing a partial batch |
| `maxRetries` | `2` | Retry attempts with backoff (20ms, 40ms...); records still failing after retries are counted in `deadLetter` |

Use `GET /api/v2/rules` or the Web Console to monitor per-sink counters: `delivered` (successfully sent), `dropped` (skipped because the buffer was full), and `deadLetter` (failed after all retries).

## 1. Republish (Back to an MQTT Topic) {#sink-republish}

Republishes matched rule output to another MQTT topic on the broker, useful for alert fan-out or topic normalization. The target topic supports `${topic}`, `${clientid}`, `${ruleid}`, and any SQL `SELECT` output field. Built-in loop protection prevents republished messages from triggering an infinite rule cycle.

```json
{
  "id": "s_repub",
  "type": "republish",
  "topic": "alerts/${clientid}",
  "qos": 1,
  "retain": false
}
```

## 2. Kafka {#sink-kafka}

Streams matched rule outputs as JSON strings to a Kafka topic in batches. Target topics support `${topic}`, `${clientid}`, `${ruleid}`, and SQL output field templates. Use `keyField` to pick the partition key (defaults to `clientid` to keep messages from the same device ordered). Each batch awaits broker acknowledgment (10-second timeout) and retries on transient errors.

```json
{
  "id": "s_kafka",
  "type": "kafka",
  "bootstrapServers": "127.0.0.1:9092",
  "topic": "iot-alerts-${clientid}",
  "keyField": "clientid",
  "acks": "1",
  "compressionType": "lz4"
}
```

Common tuning options: `acks` defaults to `"1"` (set to `"all"` for stronger durability), and `compressionType` defaults to `"lz4"` for high-throughput IoT telemetry.

## 3. JDBC Batch Insert (MySQL / PostgreSQL) {#sink-jdbc}

Executes parameterized `INSERT` statements in transactional batches using a managed connection pool, automatically rolling back and retrying failed batches. `paramFields` binds each `?` placeholder in order and accepts `clientid`, `topic`, `ruleid`, any SQL output field, or the special `_json` value to store the entire rule output as a JSON string.

**MySQL Example:**

```json
{
  "id": "s_mysql",
  "type": "jdbc",
  "jdbcUrl": "jdbc:mysql://127.0.0.1:3306/jmqx",
  "username": "root",
  "password": "",
  "sql": "INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
  "paramFields": ["clientid", "temp", "_json"],
  "maxPoolSize": 4
}
```

**PostgreSQL Example:**

```json
{
  "id": "s_pg",
  "type": "jdbc",
  "jdbcUrl": "jdbc:postgresql://127.0.0.1:5432/jmqx",
  "username": "postgres",
  "password": "your-password",
  "sql": "INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
  "paramFields": ["clientid", "temp", "_json"],
  "maxPoolSize": 4
}
```

## 4. HTTP Webhook & 5. Log {#sink-webhook}

**HTTP Webhook** asynchronously sends each batch of matched events as a JSON array via HTTP `POST` over pooled connections, with configurable timeouts and custom headers. Non-2xx responses and network timeouts trigger automatic retries.

```json
{
  "id": "s_hook",
  "type": "webhook",
  "url": "http://127.0.0.1:9000/hook",
  "timeoutMs": 3000,
  "headers": {
    "Authorization": "Bearer your-token"
  }
}
```

**Log Sink** (`type: "log"`) writes matched events directly to the broker logs, making it ideal for validating SQL rules and inspecting extracted fields before connecting external targets:

```json
{
  "id": "s_log",
  "type": "log"
}
```

## Custom SPI Extensions (`jmqx-spi`) {#sink-spi}

Beyond the built-in targets, you can plug in custom `BrokerLifecycleHook`, `MessageBridgePlugin`, and `RuleSinkPlugin` implementations via the zero-dependency `jmqx-spi` module and `ServiceLoader`. Custom rule sinks are automatically wrapped in the async micro-batch adapter with retry and dead-letter metrics. Read the full [SPI Plugin Development guide →](/docs/features/spi-plugins), [docs/SPI_GUIDE.md ↗](https://github.com/lcwSeven/jmqx/blob/master/docs/SPI_GUIDE.md), or the runnable example in [examples/spi-plugin-demo ↗](https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo).

## Rule Engine Sinks vs. Legacy Message Bridge {#sink-vs-bridge}

For new integrations, use SQL Rule Engine sinks:

| Comparison | SQL Rule Engine Sink (Recommended) | Legacy Bridge (`config/bridge.yaml`) |
| --- | --- | --- |
| Filtering & Transform | Full `SELECT / WHERE` + 10 built-in SQL functions | Topic filter only (raw passthrough) |
| Hot Reload & Cluster Sync | Web Console / REST API v2 hot reload with automatic cluster sync | Admin console config sync |
| Supported Targets | `republish / kafka / jdbc / webhook / log` + custom SPI sinks | `kafka / rocketmq / mysql` + custom SPI bridges |
| Isolation & Metrics | Isolated buffers & batch retries with `delivered / dropped / deadLetter` | Shared global async delivery queue |
