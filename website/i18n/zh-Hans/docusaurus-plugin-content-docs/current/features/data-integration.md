---
sidebar_position: 8
title: "数据集成"
description: "对比 SQL 规则 Sink 与出站消息桥接（bridge.yaml）的选型边界，掌握 Republish、Kafka、JDBC、Webhook、Log 隔离式微批 Sink 配置以及 RocketMQ / MySQL 桥接参考。"
---

JMQX 提供两套互补的出站数据管道：**SQL 规则 Sink** 适合需要过滤、字段转换和动态管理的业务流；**消息桥接（`config/bridge.yaml`）** 适合按主题直接转发原始报文的高吞吐管道。

## 选型决策矩阵：SQL 规则 Sink vs 消息桥接 {#decision-matrix}

接入下游系统前，请根据以下维度选择更合适的机制：

| 对比维度 | SQL 规则 Sink（`rules.yaml` / `/api/v2/rules`） | 消息桥接（`config/bridge.yaml`） |
| --- | --- | --- |
| **过滤与数据转换** | 完整 SQL `SELECT`、多主题 `FROM`、`WHERE`、字段投影、别名与 10 个内置函数 | 仅支持主题过滤器匹配（`topicFilters` / `<type>.sourceTopicFilters`），原样转发载荷 |
| **热更新与管理方式** | 支持控制台与 `POST`/`DELETE /api/v2/rules` 动态 CRUD（持久化至 RocksDB `cf_admin`，集群自动同步） | 声明式配置文件（`config/bridge.yaml`），支持可重载桥接装配 |
| **支持目标** | `republish`、`kafka`、`jdbc`（MySQL/PostgreSQL）、`webhook`、`log`，以及自定义 `RuleSinkPlugin` SPI | `kafka`、`rocketmq`、`mysql`，以及自定义 `MessageBridgePlugin` SPI |
| **缓冲与重试策略** | 每 Sink 独立有界队列（`8192`）、虚拟线程微批（`128` / `50` ms）、`2` 次退避重试（`20` ms / `40` ms）及死信指标 | 共享有界异步线程池（`queueCapacity=10000`，`workerCount=1`）；队列满时丢弃并打告警日志，无内置重试队列 |
| **输出数据形态** | 投影后的 `RuleActionEvent`（`data` 键值对象或 Webhook JSON 数组） | 原始 MQTT 信封（`clientId`、`topic`、`payload` 字节数组、`qos`、`retain`、`publishedAt`） |
| **典型适用场景** | 告警触发、条件路由、JSON 拍平、多 Sink 扇出、PostgreSQL/HTTP Webhook、运行时动态调整规则 | 全量原始消息归档至 Kafka、RocketMQ 或开启 `autoCreateTable` 的单张 MySQL 表 |

## 隔离式微批 Sink 架构 {#sink-architecture}

所有内置规则 Sink（以及经 `SpiRuleSinkAdapter` 包装的自定义 SPI Sink）都继承自 `AbstractBatchedRuleSink`。每个 Sink 拥有独立的有限队列与虚拟线程消费者，避免单一慢下游拖慢其他 Sink 或阻塞 Netty EventLoop：

```mermaid
flowchart LR
    A["命中的 RuleActionEvent"] --> B["有界 ArrayBlockingQueue (queueCapacity = 8192)"]
    B -->|"队列已满"| D["累加 dropped"]
    B --> C["虚拟线程: jmqx-rule-sink-<type>-<id>"]
    C --> E["聚合成微批 (maxBatchSize = 128 或 maxLingerMs = 50 ms)"]
    E --> F["writeBatch(batch)"]
    F -->|"成功"| M1["累加 delivered"]
    F -->|"失败 (attempt <= maxRetries)"| R["退避休眠 (20 ms, 然后 40 ms) + retried++"]
    R --> F
    F -->|"重试耗尽"| M2["累加 deadLetter + 告警日志"]
```

| 默认常量 | 默认值 | 含义 |
| --- | --- | --- |
| `DEFAULT_QUEUE_CAPACITY` | `8192` | 单 Sink 有界队列容量，写满后新事件计入 `dropped`。 |
| `DEFAULT_MAX_BATCH_SIZE` | `128` | 单次 `writeBatch` 调用最多拉取的事件条数。 |
| `DEFAULT_MAX_LINGER_MS` | `50` | 拉取首个队列事件时的最长等待时间（毫秒）。 |
| `DEFAULT_MAX_RETRIES` | `2` | 失败后按 `20 ms × 2^attempt`（`20 ms`、`40 ms`）退避重试的次数（`log` Sink 为 `0`）。 |
| **可观测指标** | `enqueued`、`delivered`、`dropped`、`deadLetter`、`retried` | 通过 `GET /api/v2/rules` 按 Sink 实时查询。 |

## 5 种内置 SQL 规则 Sink 配置 {#rule-sinks}

可在 `config/rules.yaml` 的 `jmqx.rules.definitions[].sinks` 中声明，也可通过 JSON 提交至 `POST /api/v2/rules`。

### 1. 重发布 Sink（`republish`） {#sink-republish}

使用动态主题模板将命中事件重新投递回 Broker，支持 `${topic}`、`${clientid}`（或 `${clientId}`）、`${ruleid}`（或 `${ruleId}`）以及任意投影字段 `${<field>}`。

```yaml title="config/rules.yaml (republish)"
sinks:
  - id: s_repub
    type: republish
    topic: alerts/${clientid}
    qos: 1
    retain: false
```

- **载荷编码规则**：如果投影后的 `data` Map 仅包含单个 `payload` 键且值为 `String` 或 `byte[]`，则直接发布原始字节；否则将 `data` 序列化为 JSON。
- **内置防环保护**：`publishRuleRepublish` 以内部来源 `$rule` 发布，并显式传入 `evaluateRules = false`。重发布的消息会正常投递给订阅客户端，但**不会再次进入规则引擎**，即使目标主题与规则自身的 `FROM` 过滤器重叠也不会引发死循环。

### 2. Kafka Sink（`kafka`） {#sink-kafka}

内置 `KafkaProducer`（默认 `LINGER_MS = 10`、`BATCH_SIZE = 65536`，每批发送确认超时 `10` 秒），支持动态主题模板（`${topic}`、`${clientid}`、`${ruleid}`、`${<field>}`）。

```yaml title="config/rules.yaml (kafka)"
sinks:
  - id: s_kafka
    type: kafka
    bootstrapServers: 127.0.0.1:9092
    topic: jmqx-alerts-${clientid}
    keyField: clientid          # 可填 clientid、topic、ruleid 或任意投影字段
    acks: "1"                   # 默认: "1"
    compressionType: lz4        # 默认: "lz4"
```

### 3. JDBC Sink（`jdbc` — MySQL 与 PostgreSQL） {#sink-jdbc}

基于 HikariCP 连接池与 `PreparedStatement.addBatch()` / `executeBatch()` 执行事务性批量写入，出错自动回滚。`paramFields` 支持特殊占位符：`_json`（将整个投影 `data` Map 序列化为 JSON）、`clientid`、`topic`、`ruleid` 以及任意投影字段（嵌套 `Map` / `List` 自动转 JSON）。

```yaml title="config/rules.yaml (jdbc — MySQL)"
sinks:
  - id: s_mysql
    type: jdbc
    jdbcUrl: jdbc:mysql://127.0.0.1:3306/jmqx
    username: root
    password: ""
    sql: INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)
    paramFields: [clientid, temp, _json]
    maxPoolSize: 4              # 默认: 4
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

### 4. Webhook Sink（`webhook`） {#sink-webhook}

复用 `OkHttpClient` 连接池，以 `Content-Type: application/json; charset=utf-8` 批量发送 HTTP `POST` 请求（最小有效超时钳制为 `200` ms）。非 `2xx` 响应会触发重试并最终计入 `deadLetter`。

```yaml title="config/rules.yaml (webhook)"
sinks:
  - id: s_hook
    type: webhook
    url: http://127.0.0.1:9000/hook
    timeoutMs: 3000             # 默认: 3000
    headers:
      Authorization: "Bearer replace-me"
      X-Source: "jmqx"
```

每次请求体均为 `RuleActionEvent` 记录组成的 **JSON 数组**：

```json title="Webhook HTTP POST 请求体 Schema (List<RuleActionEvent>)"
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

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `ruleId` | `string` | 命中的规则唯一标识。 |
| `sourceTopic` | `string` | 消息到达时的原始 MQTT 主题。 |
| `clientId` | `string` | 发布消息的客户端 ID。 |
| `data` | `object` | 规则 `SELECT` 子句投影生成的键值对象。 |
| `matchedAtMs` | `number` | 消息接入时的 Unix 毫秒时间戳。 |

### 5. Log Sink（`log`） {#sink-log}

以 `INFO` 级别及 `[RULE][LOG]` 前缀输出命中事件至 Broker 日志，适用于无外部依赖的规则调试（`maxRetries = 0`）。

```yaml title="config/rules.yaml (log)"
sinks:
  - id: s_log
    type: log
```

## 出站消息桥接（`config/bridge.yaml`） {#message-bridge}

若只需按主题高性能转发原始消息而无需 SQL 计算，请启用 `config/bridge.yaml` 中的出站桥接管道：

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

| 配置段 | 关键行为与默认值 |
| --- | --- |
| `topicFilters` | 全局逗号分隔 MQTT 过滤器；留空表示匹配除控制台外的所有主题。每个目标可通过 `<type>.sourceTopicFilters` 单独覆盖。 |
| `async.*` | 使用固定线程池与有界 `ArrayBlockingQueue`（`queueCapacity` 最小 `1024`、默认 `10000`；`workerCount` 最小 `1`）。队列满时丢弃新消息并输出 `[BRIDGE] async queue is full, drop message topic=...`。 |
| `kafka.*` | 原始 Kafka 生产者（默认 `acks: "1"`、`compressionType: none`，高吞吐建议改为 `lz4` 或 `snappy`）。 |
| `rocketmq.*` | 使用 `DefaultMQProducer`，默认 `syncSend: false`、`timeoutMs: 3000`。 |
| `mysql.*` | 使用 HikariCP 连接池（`minIdle: 1`、`maxSize: 8`、`connectionTimeoutMs: 3000`、`idleTimeoutMs: 60000`、`maxLifetimeMs: 600000`）。当 `autoCreateTable: true` 时自动创建包含 `(id, client_id, topic, payload, qos, retain, published_at)` 列的 `jmqx_bridge_message` 表。 |

## 运维与排障 {#operations}

- **监控 Sink 健康度**：调用 `GET /api/v2/rules` 查看每个 Sink 的 `enqueued`、`delivered`、`dropped`、`deadLetter` 与 `retried`。`dropped` 持续升高说明下游消费慢于写入速率；`deadLetter` 上升通常意味着 HTTP `4xx`/`5xx`、SQL 字段不匹配或下游不可达。
- **避免重复转发**：除非业务明确需要，不要在 `bridge.yaml` 与 `kafka`/`jdbc` 规则 Sink 中同时镜像相同主题。
- **Webhook 幂等性**：网络超时会触发 `20 ms` / `40 ms` 重试，请确保 Webhook 接收端具备幂等去重能力（例如基于 `ruleId + clientId + sourceTopic + matchedAtMs`）。
- **关联文档**：[SQL 规则引擎](./rule-engine.md)、[SPI 插件开发](./spi-plugins.md)、[可观测性与管理控制台](../deployment-and-ops/observability-and-tracing.md)、[配置参考](../best-practices/configuration-reference.md)及交互式 [REST API 参考](/api)。
