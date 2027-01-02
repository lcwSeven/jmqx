---
sidebar_position: 3
title: "SQL 规则引擎使用指南"
description: "使用熟悉的 SQL 语句（SELECT ... FROM ... WHERE ...）实时筛选 MQTT 消息、提取嵌套 JSON 字段并转换数据，再将结果推送到告警主题、Kafka、数据库或 HTTP Webhook。规则修改后无需重启节点即可热生效，并在集群各节点间自动同步。"
---

使用熟悉的 SQL 语句（SELECT ... FROM ... WHERE ...）实时筛选 MQTT 消息、提取嵌套 JSON 字段并转换数据，再将结果推送到告警主题、Kafka、数据库或 HTTP Webhook。规则修改后无需重启节点即可热生效，并在集群各节点间自动同步。

## SQL 语法结构 {#re-syntax}

每条规则由三部分组成：`SELECT` 指定要提取或转换的字段，`FROM` 指定要监听的 MQTT 主题过滤器（支持 `+` 和 `#` 通配符，需使用双引号包裹），可选的 `WHERE` 用于过滤满足条件的消息。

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

如需直接转发完整消息上下文，也可以使用 `SELECT * FROM "sensors/#"`。当 SQL 中未引用任何 `payload.*` 字段或 `*` 时，系统会跳过 JSON 解析，进一步降低消息处理开销。

## 内置事件上下文字段 {#re-context}

编写 `SELECT` 与 `WHERE` 时，可直接引用以下消息字段；对于 JSON 消息体，支持通过点号访问嵌套对象和数组元素（例如 `payload.metrics.cpu` 或 `payload.readings.0`）。

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| `clientid` | String | 发布消息的客户端 ID |
| `username` | String | 发布消息的客户端用户名 |
| `topic` | String | 实际发布主题名 |
| `payload` | JSON / String | 消息载荷；引用 JSON 子字段或 `*` 时自动按 JSON 解析，否则保留原始字符串 |
| `payload.a.b` | Any | 嵌套 JSON 字段或数组下标点号访问 |
| `qos` | Number | 消息 QoS 等级（0 / 1 / 2） |
| `retain` | Boolean | Retain 保留消息标记 |
| `timestamp` | Long | Broker 接收时间戳（毫秒） |
| `user_properties` | Map | MQTT 5.0 `User Properties`（也可通过 `user_properties.key` 或 `headers.key` 读取单个键值） |

## 全部 10 个内置 SQL 函数 {#re-functions}

内置函数可用于 `SELECT` 字段转换以及 `WHERE` 条件判断：

| 函数签名 | 说明 | 示例 |
| --- | --- | --- |
| `upper(s)` | 转为大写 | `upper('ok')` → `"OK"` |
| `lower(s)` | 转为小写 | `lower('HIGH')` → `"high"` |
| `trim(s)` | 去除首尾空白字符 | `trim(' hi ')` → `"hi"` |
| `strlen(s)` | 返回字符串长度 | `strlen(payload.sn) >= 8` |
| `coalesce(a, b, ...)` | 返回第一个非 null 的值 | `coalesce(payload.id, clientid)` |
| `abs(n)` | 返回数值绝对值 | `abs(payload.offset) > 3` |
| `round(n)` | 四舍五入取整 | `round(payload.temp)` |
| `concat(a, b, ...)` | 拼接多个参数为字符串 | `concat(clientid, ':', topic)` |
| `regex_match(s, pattern)` | 正则表达式匹配 | `regex_match(topic, '^factory/')` |
| `json_encode(obj)` | 将对象序列化为 JSON 字符串 | `json_encode(payload)` |

### 常见物联网规则示例

**1. 设备高温告警与字段标准化**：仅筛选 80 度以上的房间传感器数据，并补全默认单位。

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

**2. 低电量筛选与标识补全**：设备未上报 `device_id` 时自动回退为 `clientid`，便于统一写入告警表。

```sql
SELECT
  coalesce(payload.device_id, clientid) AS device_id,
  payload.battery AS battery,
  json_encode(payload) AS raw_payload
FROM "devices/#"
WHERE payload.battery < 20
```

**3. 产线故障事件路由**：校验序列号长度并统一转为小写状态码，方便推送至下游 Kafka 主题。

```sql
SELECT
  clientid,
  lower(trim(payload.status)) AS status,
  payload.error_code AS error_code,
  concat(clientid, ':', payload.error_code) AS event_key
FROM "factory/+/events"
WHERE strlen(payload.sn) >= 8 AND lower(payload.status) = 'error'
```

## 规则管理、`rules.yaml` 与集群热同步 {#re-lifecycle}

JMQX 提供三种管理规则的方式，所有变更均**无需重启服务**，且会自动同步至集群内的所有节点：

- **Web 控制台**：在「SQL 规则引擎」页面可视化新建、编辑、启停和删除规则，并查看每条规则与 Sink 的运行计数。
- **REST API v2**：通过 `GET /api/v2/rules`、`POST /api/v2/rules` 和 `DELETE /api/v2/rules/{id}` 接入 CI/CD 或运维平台。提交前会自动校验 SQL 语法；如果语法有误，接口会直接返回 HTTP `400`，不会创建无效规则。
- **声明式配置文件（`config/rules.yaml`）**：适合将基础规则纳入版本控制。除类路径下的 `config/rules.yaml` 外，还可通过启动参数 `-Djmqx.rules.file=/path/to/rules.yaml` 指定外部文件。

**生效优先级**：通过 Web 控制台或 REST API 创建、修改并持久化的规则优先级最高。服务启动加载 `rules.yaml` 时，只会注册当前尚不存在的规则 ID，因此重启不会覆盖线上的热更新结果。

### 通过 REST API 创建或更新规则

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
# 查询全部规则及投递指标
curl -u admin:"$ADMIN_PASSWORD" http://127.0.0.1:18081/api/v2/rules

# 删除指定规则（自动同步至全集群）
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/rules/high_temp_alert
```

### 通过 `config/rules.yaml` 声明规则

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
