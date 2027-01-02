---
sidebar_position: 3
title: "SQL Rule Engine Guide"
description: "Use familiar SQL statements (SELECT ... FROM ... WHERE ...) to filter MQTT messages in real time, extract nested JSON fields, transform values, and route alerts or telemetry to downstream systems. Rules hot-reload without restarting nodes and automatically sync across every node in a cluster."
---

Use familiar SQL statements (SELECT ... FROM ... WHERE ...) to filter MQTT messages in real time, extract nested JSON fields, transform values, and route alerts or telemetry to downstream systems. Rules hot-reload without restarting nodes and automatically sync across every node in a cluster.

## SQL Syntax Structure {#re-syntax}

Every rule has three parts: `SELECT` defines the fields to extract or transform, `FROM` specifies the MQTT topic filter to match (supports `+` and `#` wildcards inside double quotes), and an optional `WHERE` clause filters messages by condition.

```sql
SELECT
  clientid,
  topic,
  payload.temp AS temp,
  upper(coalesce(payload.unit, 'c')) AS unit,
  concat('alert:', clientid) AS tag
FROM "sensors/+/data"
WHERE payload.temp > 80 AND regex_match(topic, '^sensors/room')
```

To forward the full message context, use `SELECT * FROM "sensors/#"`. When a rule does not reference any `payload.*` field or `*`, JSON parsing is skipped automatically to reduce message processing overhead.

## Built-in Event Context Fields {#re-context}

Reference the following fields directly in `SELECT` and `WHERE` clauses. For JSON payloads, use dot notation to reach nested objects and array items (for example, `payload.metrics.cpu` or `payload.readings.0`).

| Field | Type | Description |
| --- | --- | --- |
| `clientid` | String | Client ID that published the message |
| `username` | String | Username of the publishing client |
| `topic` | String | Actual publish topic name |
| `payload` | JSON / String | Message payload; parsed as JSON only when JSON subfields or `*` are referenced, otherwise kept as a string |
| `payload.a.b` | Any | Dot-notation access for nested JSON fields and array indices |
| `qos` | Number | Message QoS level (0 / 1 / 2) |
| `retain` | Boolean | Retain flag |
| `timestamp` | Long | Broker receive timestamp (milliseconds) |
| `user_properties` | Map | MQTT 5.0 `User Properties` (read individual entries via `user_properties.key` or `headers.key`) |

## All 10 Built-in SQL Functions {#re-functions}

Built-in functions can be used in both `SELECT` projections and `WHERE` conditions:

| Function Signature | Description | Example |
| --- | --- | --- |
| `upper(s)` | Convert to uppercase | `upper('ok')` → `"OK"` |
| `lower(s)` | Convert to lowercase | `lower('HIGH')` → `"high"` |
| `trim(s)` | Trim leading and trailing whitespace | `trim(' hi ')` → `"hi"` |
| `strlen(s)` | Return string length | `strlen(payload.sn) >= 8` |
| `coalesce(a, b, ...)` | Return the first non-null value | `coalesce(payload.id, clientid)` |
| `abs(n)` | Return numeric absolute value | `abs(payload.offset) > 3` |
| `round(n)` | Round to the nearest integer | `round(payload.temp)` |
| `concat(a, b, ...)` | Concatenate multiple arguments into a string | `concat(clientid, ':', topic)` |
| `regex_match(s, pattern)` | Regular expression match | `regex_match(topic, '^factory/')` |
| `json_encode(obj)` | Serialize an object to a JSON string | `json_encode(payload)` |

### Practical IoT Rule Examples

**1. High-temperature alert with normalized fields**: match only room sensors reporting above 80 degrees and supply a default unit.

```sql
SELECT
  clientid,
  topic,
  round(payload.temp) AS temp_c,
  upper(coalesce(payload.unit, 'c')) AS unit,
  timestamp
FROM "sensors/+/telemetry"
WHERE payload.temp > 80 AND regex_match(topic, '^sensors/room-')
```

**2. Low-battery warning with fallback identifier**: fall back to `clientid` when `device_id` is omitted, ready for insertion into an alerts table.

```sql
SELECT
  coalesce(payload.device_id, clientid) AS device_id,
  payload.battery AS battery,
  json_encode(payload) AS raw_payload
FROM "devices/#"
WHERE payload.battery < 20
```

**3. Factory error event routing**: validate serial number length and normalize status strings before routing events to a Kafka topic.

```sql
SELECT
  clientid,
  lower(trim(payload.status)) AS status,
  payload.error_code AS error_code,
  concat(clientid, ':', payload.error_code) AS event_key
FROM "factory/+/events"
WHERE strlen(payload.sn) >= 8 AND lower(payload.status) = 'error'
```

## Managing Rules, `rules.yaml` & Cluster Hot-Sync {#re-lifecycle}

JMQX supports three ways to manage rules. Every change takes effect **without restarting the broker** and automatically replicates across all nodes in a cluster:

- **Web Console**: create, edit, enable/disable, and delete rules from the "SQL Rule Engine" page, and monitor delivery counters for each rule and sink.
- **REST API v2**: integrate rule automation into CI/CD or operations tools using `GET /api/v2/rules`, `POST /api/v2/rules`, and `DELETE /api/v2/rules/{id}`. SQL syntax is validated before saving; invalid SQL immediately returns HTTP `400` and is never activated.
- **Declarative file (`config/rules.yaml`)**: keep baseline rules in version control. In addition to `config/rules.yaml` on the classpath, you can point to an external file with `-Djmqx.rules.file=/path/to/rules.yaml`.

**Precedence**: rules created or updated through the Web Console or REST API persist and take highest priority. On startup, `rules.yaml` only registers rule IDs that do not already exist, so restarts never overwrite live changes.

### Create or Update Rules via REST API

```bash
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/rules \
  -H "Content-Type: application/json" \
  -d '{
    "id": "high_temp_alert",
    "sql": "SELECT clientid, topic, payload.temp AS temp FROM \"sensors/+/data\" WHERE payload.temp > 80",
    "enabled": true,
    "sinks": [
      {
        "id": "s1",
        "type": "republish",
        "topic": "alerts/${clientid}",
        "qos": 1,
        "retain": false
      }
    ]
  }'
```

```bash
# List all rules and delivery metrics
curl -u admin:"$ADMIN_PASSWORD" http://127.0.0.1:18081/api/v2/rules

# Delete a rule (automatically synced across the cluster)
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/rules/high_temp_alert
```

### Declare Rules in `config/rules.yaml`

```ini title="config/rules.yaml"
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
