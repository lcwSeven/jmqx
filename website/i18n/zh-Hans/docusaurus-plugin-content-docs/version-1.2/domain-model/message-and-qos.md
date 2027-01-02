---
sidebar_position: 4
title: "消息与 QoS"
description: "深入了解 JMQX 的 QoS 0/1/2 握手流程、BrokerInflightManager 时间轮重试、主题别名压缩、MQTT 5.0 元数据属性以及请求/响应模式。"
---

**消息（Message）** 由应用载荷、目标主题、服务质量等级（QoS）以及可选的元数据属性组成。JMQX 支持通过 `maxQos` 统一限制最高 QoS，使用 `O(1)` 哈希时间轮驱动飞行消息重试，并端到端透传 MQTT 5.0 属性。

## 理解 QoS 等级

每条 MQTT 消息都要选择一个 **QoS（服务质量等级）**，在速度与可靠性之间做权衡。可以类比日常寄信：

- **QoS 0 — 平信（最多一次）**：发出去就不管，速度最快、开销最小，但极端情况下可能丢件。适合温度等高频上报，偶尔少一条无关紧要。
- **QoS 1 — 挂号信（至少一次）**：必须收到回执才算送达，未确认会自动重发，保证消息不丢；但重试交错时偶尔可能重复一次。
- **QoS 2 — 签收确认回执（恰好一次）**：通过四步握手确保消息**不丢且仅送达一次**。适合计费、控制指令或安全告警等绝对不能重复的关键场景。

<DocDiagram name="qos-comparison" />

## QoS 等级与 `maxQos` 封顶

| QoS 等级 | 投递保证 | 握手报文 | 飞行状态持久化 | 重试策略 |
| --- | --- | --- | --- | --- |
| **QoS 0** | 最多一次（发后即忘） | `PUBLISH` | 无 | 不重试（套接字不可写时直接丢弃） |
| **QoS 1** | 至少一次（可能重复） | `PUBLISH` → `PUBACK` | `cf_qos1`（RocksDB） | `5000ms × 3` 次 |
| **QoS 2** | 恰好一次（不丢不重） | `PUBLISH` → `PUBREC` → `PUBREL` → `PUBCOMP` | `cf_qos2`（RocksDB） | `5000ms × 5` 次 |

任意一次出站投递的实际生效 QoS 取三者最小值：

```text
effectiveQos = min(publishQos, subscriptionGrantedQos, jmqx.broker.maxQos)
```

在 `jmqx-app/src/main/resources/config/broker.yaml` 中，`jmqx.broker.maxQos` 默认为 `2`（同时支持 QoS 0/1/2）。若调低为 `1`，JMQX 会在 MQTT 5.0 `CONNACK` 中通告 `Maximum QoS = 1` 并在 `SUBACK` 中自动降级授予的 QoS。

## QoS 1 投递时序图

在 QoS 1 下，发送方会保留消息直到收到匹配报文标识符（`packetId`）的 `PUBACK`：

<DocDiagram name="qos1-sequence" />

由于重试报文可能与延迟到达的 `PUBACK` 交错，QoS 1 订阅端应当具备幂等消费能力。

## QoS 2 投递时序图（含 `0x92`）

QoS 2 通过四步握手确保每条消息在应用层恰好提交一次：

<DocDiagram name="qos2-sequence" />

:::note MQTT 5.0 `PUBCOMP (0x92)` 语义
遵循 MQTT-4.3.3-6：如果 JMQX 收到的 `PUBREL` 对应的 `packetId` 不在入站 QoS 2 记录中，会向 MQTT 5.0 客户端回复携带原因码 **`0x92`（`Packet Identifier not found`）** 的 `PUBCOMP`，而非返回 `0x00`，便于发送端准确感知状态不一致。
:::

## `BrokerInflightManager` 与时间轮重试

`BrokerInflightManager` 使用 `BrokerTimerWheel`（`O(1)` 哈希时间轮）统一调度所有未确认的 QoS 1/2 出站投递，避免高扇出场景下为每条消息创建定时任务带来的开销：

- **QoS 1 重试参数**：每 **`5000ms`** 重试一次，最多 **`3`** 次（`QOS1_RETRY_INTERVAL_MS = 5000L`、`QOS1_MAX_RETRIES = 3`）。
- **QoS 2 重试参数**：每 **`5000ms`** 重试一次，最多 **`5`** 次（`QOS2_RETRY_INTERVAL_MS = 5000L`、`QOS2_MAX_RETRIES = 5`）。
- **放弃统计指标**：耗尽重试预算仍未收到确认时，JMQX 会清理飞行记录、记录告警，并累加 Prometheus 指标 **`jmqx_broker_inflight_abandoned_after_retries`**（Micrometer 注册名为 `jmqx.broker.inflight.abandoned_after_retries`）。
- **关联丢弃指标**：因订阅端 TCP 发送缓冲不可写而丢弃的 QoS 0 消息会累加 `jmqx_broker_publish_dropped_not_writable`（`jmqx.broker.publish.dropped_not_writable`）。

## MQTT 5.0 元数据属性

`PublishAndQosProcessor` 与 `MqttProtocolSupport` 支持校验并透传以下核心 MQTT 5.0 发布属性：

| 属性 | JMQX 默认值 / 上限 | 行为说明 |
| --- | --- | --- |
| **Topic Alias（主题别名）** | `64` 个 / 连接（`TopicAliasTable`） | 在 `CONNACK` 中通告 `Topic Alias Maximum = 64`。用 2 字节整数替代重复的长主题名；非法或越界别名返回 `0x94`（`Topic Alias Invalid`）或 `0x82`（`Protocol Error`）。 |
| **Message Expiry Interval** | 客户端指定（秒）；`0` 表示永不过期 | 在离线队列与保留存储中持续扣减；入队、排空及保留查询时若已过期则立即丢弃。 |
| **Maximum Packet Size** | 来自客户端 `CONNECT`（`0` 表示不额外限制） | 防止 JMQX 向订阅端下发超出其解析能力的 `PUBLISH` 报文。 |
| **Payload Format Indicator** | `0`（二进制）或 `1`（UTF-8） | 在发布者与订阅者之间原样透传。 |
| **Content Type** | 自由 UTF-8 MIME 字符串（如 `application/json`） | 原样透传，供消费端反序列化及规则引擎使用。 |
| **User Properties** | 可重复 UTF-8 `(key, value)` 键值对 | 端到端透传，常用于链路追踪（`traceparent`）、租户标签或业务路由提示。 |
| **Subscription Identifier** | 整数 `>= 1` | 出站投递时附带，用于标识命中的订阅条目。 |

## 请求 / 响应模式

MQTT 5.0 原生支持异步 RPC，无需把回复地址硬编码进载荷。JMQX 会原样透传 **`Response Topic`** 与 **`Correlation Data`**：

<DocDiagram name="req-resp-sequence" />

生产环境落地建议：

- 使用客户端隔离的回复主题（如 `reply/<clientId>`），并配合 ACL 禁止跨客户端窃听响应。
- 为请求和响应同时设置较短的 `Message Expiry Interval`（如 `10`～`30` 秒），避免断线重连后误执行过期指令。
- 每次并发请求务必生成唯一的 `Correlation Data` 标识，以便精确关联响应。

## 关联文档

- [客户端与会话](client-and-session.md) — `Receive Maximum` 限速与崩溃安全离线队列排空。
- [主题与订阅](topic-and-subscription.md) — 主题校验、`SubId` 与 `No Local` 规则。
- [协议支持矩阵](../introduction/protocol-support.md) — 完整的 MQTT 3.1/3.1.1/5.0 支持列表。
- [持久化与耐久性](../features/persistence-and-durability.md) — 调优 `cf_qos1`、`cf_qos2` 与 `strict`/`balanced`/`memory_first`。
