---
sidebar_position: 2
title: "客户端与会话"
description: "深入了解 JMQX 如何分配客户端身份、解析用户名兜底顺序、处理 MQTT 3.1.1 与 5.0 会话过期、串行化会话接管以及安全回放离线消息队列。"
---

在 MQTT 中，**客户端（Client）**代表一次具体的网络连接，**会话（Session）**则是与 `clientId` 绑定的逻辑状态容器。TCP/WebSocket 连接可能是短暂的，但会话可以跨越断线重连，持续保留订阅关系、QoS 1/2 飞行状态与离线消息队列。

本文详解 JMQX 的客户端身份分配、用户名兜底规则、会话过期矩阵、原子会话接管与有界离线投递机制。

## 客户端身份与用户名兜底

所有客户端都从 `ConnectProcessor` 处理的 `CONNECT` 报文开始。

### `clientId` 分配与拒绝规则

| 协议版本 | `CONNECT` 中的 `clientId` | `cleanStart` / `cleanSession` | JMQX 行为 |
| --- | --- | --- | --- |
| MQTT 5.0 | 非空 | `true` 或 `false` | 按原值接受（仍受黑名单与鉴权约束） |
| MQTT 5.0 | 空 / 空白 | `true` | 自动分配 `jmqx-<uuid>`，并通过 `CONNACK`（`Assigned Client Identifier`）返回 |
| MQTT 5.0 | 空 / 空白 | `false` | 拒绝连接，返回原因码 `0x85`（`Client Identifier not valid`） |
| MQTT 3.1.1 | 非空 | `true` 或 `false` | 按原值接受 |
| MQTT 3.1.1 | 空 / 空白 | `true` | 依 MQTT 3.1.1 §3.1.3.1 自动分配 `jmqx-<uuid>`（兼容 `mosquitto_pub -V 311` 省略 `-i`） |
| MQTT 3.1.1 | 空 / 空白 | `false` | 拒绝连接，返回 `IDENTIFIER_REJECTED` |

:::note 协议细节说明
部分 Broker 会直接拒绝 MQTT 3.1.1 的空 `clientId`，而 JMQX 完整实现了 MQTT 3.1.1 §3.1.3.1：在 **MQTT 3.1.1 和 MQTT 5.0** 下，只要 `cleanStart`/`cleanSession=true`，空 `clientId` 都会获配 `jmqx-<uuid>`；在 MQTT 5.0 中还会把该 ID 写入 `CONNACK` 属性返回给客户端。
:::

### 用户名兜底顺序

鉴权插件或 ACL 规则读取连接用户名时，`ConnectProcessor.resolveConnectUsername(...)` 严格按以下三级顺序兜底：

1. **`CONNECT` 载荷中的 `userName`**：非空时优先采用。
2. **WebSocket `?username=` 查询参数**：若省略了 `CONNECT.userName`，则读取 HTTP Upgrade 握手阶段写入通道属性 `WS_USERNAME` 的值。
3. **`clientId`**：前两者均为空时，以 `clientId` 作为最终兜底主体标识。

这样可确保鉴权逻辑、审计日志与 ACL 占位符始终拿到非空的身份标识。

## 会话过期矩阵

客户端断开连接后，会话能够存活多久同时取决于协议版本和 `CONNECT` 标志位：

| 协议版本 | `cleanStart` / `cleanSession` | 过期控制字段 | 断线后保留时长 |
| --- | --- | --- | --- |
| MQTT 5.0 | `true` | `Session Expiry Interval = 0`（或省略） | 断线即销毁 |
| MQTT 5.0 | `true` | `Session Expiry Interval = N`（`1..0xFFFFFFFE`） | 存活 `N` 秒；本次以全新会话开始（`sessionPresent = false`） |
| MQTT 5.0 | `false` | `Session Expiry Interval = 0` | 断线即销毁（本次仍可恢复尚未过期的旧会话） |
| MQTT 5.0 | `false` | `Session Expiry Interval = N`（`1..0xFFFFFFFE`） | 存活 `N` 秒；若旧会话存在则恢复（`sessionPresent = true`） |
| MQTT 5.0 | `true` 或 `false` | `Session Expiry Interval = 0xFFFFFFFF` | **永不过期**（直至被删除或覆盖） |
| MQTT 3.1.1 | `true`（`1`） | 不支持配置 | 断线即销毁 |
| MQTT 3.1.1 | `false`（`0`） | `jmqx.broker.session.persistentExpirySeconds` | 保留配置秒数（默认 `604800` = 7 天；`0` 表示永不过期） |

:::warning `cleanStart=false` 不等于永久保留
在 MQTT 5.0 中，仅设置 `cleanStart=false` **不会**让会话在断线后一直保留。如果省略 `Session Expiry Interval`（默认 `0`），断线瞬间会话就会被销毁。需要持久离线订阅的 MQTT 5.0 客户端务必显式传入正整数或 `0xFFFFFFFF`。
:::

## 原子会话接管（`0x8E`）

同一时刻不允许两条活跃连接共享同一个 `clientId`。新连接通过鉴权后，`BrokerSessionCoordinator` 会串行化执行接管流程，杜绝旧连接清理与新会话创建之间发生竞态：

```mermaid
sequenceDiagram
  participant Old as 旧连接 (相同 clientId)
  participant Broker as JMQX Broker (Coordinator)
  participant Core as Core 多数派 (集群模式)
  participant New as 新连接 (相同 clientId)

  New->>Broker: CONNECT (clientId = "sensor-01")
  Note over Broker: 鉴权、黑名单与遗嘱校验通过
  Broker->>Core: 申请 "sensor-01" 会话归属权
  Core-->>Broker: 归属权转移完成（异地旧节点收到通知）
  Broker->>Old: DISCONNECT (0x8E Session Taken Over, MQTT 5.0)
  Note over Broker,Old: 关闭旧通道并标记接管状态
  par 串行且幂等的旧连接清理
    Broker->>Broker: 解绑旧通道，绝不误删新会话状态
    Note over Broker: 抑制旧连接断开触发的重复遗嘱消息
  and 新会话激活
    Broker->>Broker: 绑定新通道，恢复订阅与飞行窗口
    Broker->>New: CONNACK (sessionPresent = true/false)
    Broker->>New: 回放离线队列（受 Receive Maximum 限速）
  end
```

接管流程的核心保障：

- **明确的 MQTT 5.0 通知**：被顶替的 MQTT 5.0 旧客户端在断连前会收到 `DISCONNECT (0x8E Session Taken Over)`，便于客户端执行退避而非立刻无限抢占重连。
- **不会误删新会话**：旧通道的关闭回调与新会话创建串行执行并幂等校验通道归属，因此迟到的 TCP 断连事件绝不会清空新会话的订阅或飞行状态。
- **不会重复发布遗嘱**：由于归属权已平滑移交给新连接，Broker 不会为被接管的旧连接触发多余的 Last Will and Testament（LWT）遗嘱消息。

## 离线消息队列与崩溃安全排空

每个持久会话都持有一个线程安全且有界的 `OfflineMessageQueue`，用于在客户端离线或触发流控背压时缓冲 QoS 1 和 QoS 2 消息。

### 容量、溢出与过期策略

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| 队列容量 | `1000` 条 / 会话 | 由 `OfflineMessageQueue.DEFAULT_MAX_CAPACITY` 定义 |
| 溢出策略 | `DROP_OLDEST` | 丢弃最旧消息以接纳新消息；内部枚举同时支持 `DROP_NEWEST` 与 `DISCONNECT` |
| 消息过期 | 入队**与**排空时双重检查 | 已超过 MQTT 5.0 `Message Expiry Interval` 的消息会被直接丢弃 |
| 持久化后端 | 统一 RocksDB（`cf_offline`） | `balanced` 或 `strict` 模式下可跨进程重启保留（见 [持久化与耐久性](../features/persistence-and-durability.md)） |

### 崩溃安全排空与 `Receive Maximum` 流控

当客户端携带 `sessionPresent = true` 重连后，JMQX 按以下两步安全回放消息：

1. **按 `Receive Maximum` 节奏下发**：JMQX 严格遵循 MQTT 5.0 客户端声明的 `Receive Maximum`（省略或 MQTT 3.1.1 下默认为 `65535`），绝不会让未确认的 QoS 1/2 飞行消息数超出客户端接收窗口。
2. **先持久化飞行状态、再删除离线副本**：将消息从 `OfflineMessageQueue` 迁入出站飞行窗口时，**仅在 QoS 1/2 飞行记录落盘成功后**才删除离线队列中的副本。即使重连回放途中发生进程崩溃，消息依然安全留在队列中，不会丢失。

## 配置与关键参数

`jmqx-app/src/main/resources/config/broker.yaml` 中的相关配置：

```yaml
jmqx:
  broker:
    # 读空闲超时（秒），0 表示禁用。
    readerIdleSeconds: 120
    # MQTT 3.1.1 cleanSession=0 会话在断线后的保留时长（秒）。
    # 默认 604800（7 天）；设为 0 表示永不过期。
    session:
      persistentExpirySeconds: 604800
    # 遗嘱载荷最大字节数（超出时直接拒绝 CONNECT）。
    maxWillPayloadBytes: 1048576
```

如需在重启风暴期间对 `CONNECT` 请求进行限流（`rateLimit.connect.*`），请参考 [限流与流控](../features/rate-limiting-and-flow-control.md)。

## 常见误区与最佳实践

- **杜绝 `0x8E` 互踢死循环**：两台边缘网关如果误用了相同的硬编码 `clientId`，双方会不断互相发送 `0x8E`。务必使用硬件序列号/IMEI/UUID 构造唯一 `clientId`；纯上报短连接可置空 `clientId` 并配合 `cleanStart=true`。
- **避免 MQTT 3.1.1 僵尸会话堆积**：在默认 `persistentExpirySeconds: 604800` 下，已下线但曾使用 `cleanSession=0` 的设备会持续堆积离线消息长达 7 天。无状态采集端应始终使用 `cleanSession=1`。
- **为受限设备设置合理的 `Receive Maximum`**：内存较小的 MCU 在 MQTT 5.0 `CONNECT` 中应声明较小的 `Receive Maximum`（例如 `16` 或 `32`），避免重连瞬间的回放流量打爆 TLS 缓冲区。
- **合理控制 `maxWillPayloadBytes`**：过大的遗嘱载荷会在 `CONNECT` 鉴权前被直接拒绝，建议遗嘱保持精简（通常为小于 4 KB 的 JSON）。

## 关联文档

- [主题与订阅](topic-and-subscription.md) — 订阅如何绑定到会话并执行数量限制。
- [消息与 QoS](message-and-qos.md) — `BrokerInflightManager` 如何管理回放后的 QoS 1/2 投递。
- [保留消息与遗嘱](../features/retained-and-will.md) — 遗嘱延迟间隔与持久化细节。
- [限流与流控](../features/rate-limiting-and-flow-control.md) — 应对 `CONNECT` 风暴与 `PUBLISH` 突发流量。
