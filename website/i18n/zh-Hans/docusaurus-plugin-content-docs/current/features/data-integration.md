---
sidebar_position: 4
title: "数据集成 Sink 与消息桥接"
description: "规则匹配后的消息会被写入对应 Sink 的独立缓冲区，并由后台按批次异步发送。即使外部数据库、Kafka 或 HTTP Webhook 出现延迟或短暂故障，也不会拖慢或阻塞线上 MQTT 消息的正常收发。"
---

规则匹配后的消息会被写入对应 Sink 的独立缓冲区，并由后台按批次异步发送。即使外部数据库、Kafka 或 HTTP Webhook 出现延迟或短暂故障，也不会拖慢或阻塞线上 MQTT 消息的正常收发。

## 异步缓冲与批量投递机制 {#sink-arch}

每个规则 Sink 都彼此独立运行：一条规则可以同时绑定多个 Sink（例如同时写 Kafka 和 Webhook），其中某个目标变慢只会影响它自己的缓冲区，不会波及其他 Sink 或实时 MQTT 通信。

| 默认参数 | 默认值 | 说明 |
| --- | --- | --- |
| `queueCapacity` | `8192` | 单个 Sink 的独立缓冲容量；队列满时直接丢弃新事件并计入 `dropped`，避免阻塞 MQTT 收发 |
| `maxBatchSize` | `128` | 单次异步批量发送的最大记录数 |
| `maxLingerMs` | `50 ms` | 攒批最长等待时间，达到批次大小或超时即刻发送 |
| `maxRetries` | `2` | 发送失败后的退避重试次数（间隔 20ms、40ms 递增）；重试耗尽后计入 `deadLetter` |

通过 `GET /api/v2/rules` 或 Web 控制台，可随时查看每个 Sink 的 `delivered`（成功投递数）、`dropped`（缓冲满丢弃数）与 `deadLetter`（重试耗尽失败数）指标，方便排查下游健康状况。

## 1. Republish（重发布回 MQTT 主题） {#sink-republish}

将规则处理后的结果重新发布到 Broker 内的另一个 MQTT 主题，适合做告警分发或主题格式归一化。目标主题支持 `${topic}`、`${clientid}`、`${ruleid}` 以及任意 SQL `SELECT` 输出字段作为模板变量；系统内置防回环保护，避免重发布消息再次触发无限循环。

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

批量将规则输出以 JSON 字符串发送到指定 Kafka 主题。目标主题同样支持 `${topic}`、`${clientid}`、`${ruleid}` 及输出字段模板；可通过 `keyField` 指定分区键（默认使用 `clientid`，确保同一设备的消息保持有序），每批发送后等待 Broker 确认（10 秒超时），失败自动重试。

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

常用配置项：`acks` 默认为 `"1"`（如需更高持久性可设为 `"all"`），`compressionType` 默认为 `"lz4"`，适合高吞吐物联网遥测场景。

## 3. JDBC 批量入库（MySQL / PostgreSQL） {#sink-jdbc}

使用数据库连接池以事务批处理方式执行自定义 `INSERT` 语句，写入失败时会自动回滚当前批次并按策略重试。`paramFields` 按顺序绑定 SQL 中的 `?` 占位符，除 `clientid`、`topic`、`ruleid` 与任意 SQL 输出字段外，还支持特殊变量 `_json`，用于将整条规则结果序列化为 JSON 字符串写入单列。

**MySQL 示例：**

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

**PostgreSQL 示例：**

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

## 4. HTTP Webhook 与 5. Log {#sink-webhook}

**HTTP Webhook** 通过复用连接池将每批匹配事件以 JSON 数组的形式异步 `POST` 至目标 URL，可自定义请求超时时间与认证请求头；若对方返回非 2xx 状态码或连接超时，会自动触发重试。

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

**Log Sink**（`type: "log"`）会直接将匹配结果输出到服务日志，适合在上线前快速调试规则 SQL 和检查提取出的字段内容：

```json
{
  "id": "s_log",
  "type": "log"
}
```

## 自定义 SPI 扩展（`jmqx-spi`） {#sink-spi}

除了内置目标外，你可以通过零运行时依赖的 `jmqx-spi` 模块（`ServiceLoader` 自动发现）编写自定义 `BrokerLifecycleHook`、`MessageBridgePlugin` 与 `RuleSinkPlugin`。自定义规则 Sink 会自动接入异步微批队列与重试/死信指标。详见 [SPI 插件扩展开发指南 →](/docs/features/spi-plugins)、[docs/SPI_GUIDE.md ↗](https://github.com/lcwSeven/jmqx/blob/master/docs/SPI_GUIDE.md) 与可运行示例 [examples/spi-plugin-demo ↗](https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo)。

## 规则引擎 Sink 与传统 Message Bridge 对比 {#sink-vs-bridge}

新建数据集成任务时，建议优先使用 SQL 规则引擎 Sink：

| 对比项 | SQL 规则引擎 Sink（推荐） | 传统 Bridge（`config/bridge.yaml`） |
| --- | --- | --- |
| 过滤与转换 | 支持完整 `SELECT / WHERE` 与 10 个内置 SQL 函数 | 仅支持主题过滤（原样透传） |
| 热更新与集群同步 | Web 控制台 / REST API v2 热发布，自动同步至全集群 | 通过管理控制台配置同步 |
| 支持目标 | `republish / kafka / jdbc / webhook / log` + 自定义 SPI Sink | `kafka / rocketmq / mysql` + 自定义 SPI Bridge |
| 故障隔离与指标 | 独立缓冲与批量重试，提供 `delivered / dropped / deadLetter` 计数 | 共享全局异步发送队列 |
