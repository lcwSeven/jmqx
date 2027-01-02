---
sidebar_position: 2
title: "保留消息与遗嘱消息（LWT）"
description: "通过内存/RocksDB 双层上限管理保留消息状态，并通过 MQTT 5 延迟遗嘱、重连取消以及 CONNECT 阶段 ACL 校验实现可靠的离线通知。"
---

JMQX 完整实现了 MQTT 协议中的两项核心状态连续性原语：

- **保留消息（Retained Messages）**：按主题持久化最新一条消息，让新订阅客户端无需等待下次发布即可立即获知当前状态。
- **遗嘱消息（Last Will and Testament，简称 Will / LWT）**：客户端在 `CONNECT` 时预先登记一条延迟通知，当连接异常断开或客户端发送 `DISCONNECT(0x04)` 时由 JMQX 代为发布。

两者默认均持久化在统一嵌入式 RocksDB 引擎的列族（`cf_retained` 与 `cf_will`）中，详见 [持久化与耐久性](./persistence-and-durability.md)。

## 核心概念与流程 {#architecture}

### 保留消息生命周期

- **写入 / 覆盖**：以 `retain=true` 发布非空载荷时，会保存或覆盖该精确主题对应的保留消息，并连同其过期时间同步至集群其他节点。
- **清除**：以 `retain=true` 发布**零字节（空）载荷**时，会删除该主题的保留消息并同步清除集群副本。
- **重放保留标记（MQTT-3.3.1-9）**：向新订阅者重放保留消息时，出站报文的 `RETAIN` 标志位严格保持为 `1`（true）。
- **消息过期清理（Message Expiry）**：MQTT 5.0 保留消息若携带 `Message Expiry Interval`，JMQX 会跟踪其截止时间并在过期后自动清理，避免在集群复制或重启后重放陈旧状态。
- **双层容量控制**：保留消息采用有界**内存 LRU 缓存** + 有界 **RocksDB 磁盘层**（`cf_retained`）。任一层触及上限时，均按 `jmqx.retained.overflowStrategy` 执行：
  - `evict_lru`（默认）：从**内存和磁盘两侧**同步淘汰最近最少使用的保留消息。
  - `reject_new`：保留现有条目不变，拒绝新写入的保留消息直到容量释放。

### 遗嘱消息（LWT）生命周期

当 MQTT 客户端携带遗嘱标志发起 `CONNECT` 时，JMQX 会在建立会话**之前**完成以下校验：

1. 若遗嘱载荷超过 `jmqx.broker.maxWillPayloadBytes`（默认 `1048576` 字节 / 1 MiB），直接拒绝 `CONNECT`。
2. **在 `CONNECT` 阶段对遗嘱主题执行 `PUBLISH` ACL 校验**：若无发布权限，立即以原因码 `0x87`（MQTT 5.0 `Not authorized`）或 `5`（MQTT 3.1.1）拒绝连接，防止客户端预埋越权延迟消息。
3. 当 `jmqx.will.persist.enabled=true` 时，将遗嘱消息（含 MQTT 5.0 `Will Delay Interval` 与 `Message Expiry`）持久化至 `cf_will`。

连接断开后，有效延迟时间取 `min(Will Delay Interval, Session Expiry Interval)`：

```mermaid
sequenceDiagram
  participant C as 客户端（device-42）
  participant B as JMQX Broker
  participant W as 遗嘱存储（cf_will）
  participant S as 订阅端

  C->>B: CONNECT (Will="offline", WillDelay=15s, SessionExpiry=30s)
  B->>B: 校验遗嘱主题 PUBLISH ACL（拒绝则返回 0x87 / 5）
  B->>W: 持久化遗嘱记录
  B-->>C: CONNACK（成功）

  alt 正常断开：DISCONNECT(0x00)
    C->>B: DISCONNECT (reason 0x00)
    B->>W: 丢弃遗嘱记录
  else 显式触发遗嘱：DISCONNECT(0x04)
    C->>B: DISCONNECT (reason 0x04)
    B->>S: 立即触发遗嘱发布（遵循有效延迟）
    B->>W: 删除遗嘱记录
  else 异常断开 + 延迟窗口内重连
    C--xB: TCP RST / Keepalive 超时
    B->>B: 启动定时器：min(15s, 30s) = 15s
    C->>B: 15s 内重新 CONNECT
    B->>W: 取消待发遗嘱定时器
  else 异常断开 + 延迟超时
    C--xB: TCP RST / Keepalive 超时
    B->>B: 定时器到期（15s）
    B->>S: 发布遗嘱消息 "offline"
    B->>W: 删除遗嘱记录
  end
```

## 协议语义与边界情况 {#protocol-semantics}

| 事件 | Broker 行为 | 原因码 / 结果 |
| --- | --- | --- |
| `PUBLISH`（`retain=true`，载荷 > 0 字节） | 保存/覆盖保留条目（受限于 `maxPayloadBytes` 与双层上限）。 | 携带过期时间集群同步。 |
| `PUBLISH`（`retain=true`，载荷 = 0 字节） | 删除该主题保留条目。 | 全集群清除。 |
| 新 `SUBSCRIBE` 匹配保留主题 | 若未过期则立即重放。 | 出站 `RETAIN=1`（`MQTT-3.3.1-9`）。 |
| `CONNECT` 遗嘱载荷 > `maxWillPayloadBytes` | 创建会话前拒绝连接。 | `CONNACK` 拒绝。 |
| `CONNECT` 遗嘱主题未通过 `PUBLISH` ACL | 拒绝连接且不会保存遗嘱。 | `0x87`（MQTT 5.0）/ `5`（MQTT 3.1.1）。 |
| `DISCONNECT(0x00)`（正常断开） | 优雅关闭，丢弃遗嘱。 | 不发布遗嘱。 |
| `DISCONNECT(0x04)`（携带遗嘱断开） | 显式请求发布已登记的遗嘱。 | 触发遗嘱发布。 |
| 带 `Will Delay` 与 `Session Expiry` 异常断开 | 等待 `min(Will Delay, Session Expiry)`。 | 窗口内重连则取消遗嘱。 |

## 配置参考 {#configuration}

保留消息与遗嘱持久化参数位于 `config/retained.yaml`，遗嘱载荷上限位于 `config/broker.yaml`。

```yaml title="config/retained.yaml"
jmqx:
  retained:
    # Enable retained feature globally.
    enabled: true
    # Legacy standalone RocksDB path (used only when unified engine is not provided).
    rocksdb:
      path: data/retained-rocksdb
    # Retained in-memory cache limits.
    maxEntries: 100000
    maxBytes: 268435456
    maxPayloadBytes: 1048576
    # Limits of what is kept on disk (0 = unlimited). Exceeded limits follow overflowStrategy as well:
    # evict_lru deletes the least recently used retained messages from disk, reject_new refuses new ones.
    maxPersistedEntries: 1000000
    maxPersistedBytes: 1073741824
    # Overflow policy: evict_lru or reject_new.
    overflowStrategy: evict_lru
  # Will message persistence (uses cf_will in unified engine).
  will:
    persist:
      enabled: true
      rocksdb:
        path: data/will-rocksdb
```

```yaml title="config/broker.yaml"
jmqx:
  broker:
    # Maximum allowed WILL payload bytes. CONNECT is rejected when exceeded.
    maxWillPayloadBytes: 1048576
```

| 参数 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `jmqx.retained.enabled` | `boolean` | `true` | 全局启用或关闭保留消息。 |
| `jmqx.retained.maxEntries` | `int` | `100000` | 内存 LRU 缓存最大保留消息条数。 |
| `jmqx.retained.maxBytes` | `long` | `268435456` | 内存缓存最大字节数（256 MiB）。 |
| `jmqx.retained.maxPayloadBytes` | `int` | `1048576` | 单条保留消息最大载荷字节数（1 MiB）。 |
| `jmqx.retained.maxPersistedEntries` | `long` | `1000000` | 磁盘持久化层最大条数（`0` 表示不限）。 |
| `jmqx.retained.maxPersistedBytes` | `long` | `1073741824` | 磁盘持久化层最大字节数（1 GiB，`0` 表示不限）。 |
| `jmqx.retained.overflowStrategy` | `enum` | `evict_lru` | `evict_lru`（同时淘汰**内存与磁盘**最久未用记录）或 `reject_new`。 |
| `jmqx.will.persist.enabled` | `boolean` | `true` | 将遗嘱消息持久化至 `cf_will`，使待发遗嘱可跨重启恢复。 |
| `jmqx.broker.maxWillPayloadBytes` | `int` | `1048576` | 遗嘱载荷上限（1 MiB），超限拒绝 `CONNECT`。 |

:::note 历史独立目录说明
`jmqx.retained.rocksdb.path`（`data/retained-rocksdb`）与 `jmqx.will.persist.rocksdb.path`（`data/will-rocksdb`）仅在未启用统一 RocksDB 引擎时作为回退路径使用；默认情况下均写入 `data/jmqx-rocksdb`。
:::

## 验证与指标 {#verification}

### 发布、重放与清除保留消息

```bash
# 1. 写入带 60s 过期时间的保留消息
mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -t 'devices/pump-1/status' -m 'online' -r \
  -D publish message-expiry-interval 60

# 2. 验证新订阅者立即收到 retain=1 的消息
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -t 'devices/pump-1/status' -C 1 -v

# 3. 使用空载荷 + retain=true 清除保留消息
mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -t 'devices/pump-1/status' -n -r
```

### 验证遗嘱延迟与重连取消

```bash
# 订阅端监听遗嘱主题
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -t 'devices/dev-1/lwt'

# 客户端配置 Will Delay = 10s、Session Expiry = 30s
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i dev-1 -c -t 'cmd/dev-1' \
  --will-topic 'devices/dev-1/lwt' --will-payload 'offline' --will-qos 1 \
  -D connect session-expiry-interval 30 \
  -D will will-delay-interval 10
```

若对客户端执行 `kill -9` 且 `10s` 内未重连，订阅端会收到 `offline`；若在 `10s` 内以 `dev-1` 重新连入，待发遗嘱会被取消。

### Prometheus 保留消息指标

`BrokerMetricsRegistry` 暴露以下 5 项保留消息指标（详见 [可观测性与控制台](../deployment-and-ops/observability-and-console.md)）：

| Prometheus 指标 | 说明 |
| --- | --- |
| `jmqx_retained_entries` | 当前管理的保留消息条目数。 |
| `jmqx_retained_bytes` | 当前保留消息载荷总字节数。 |
| `jmqx_retained_evicted` | 在 `evict_lru` 策略下累计淘汰的保留条目数。 |
| `jmqx_retained_rejected_capacity` | 在 `reject_new` 策略下因触及容量上限而拒绝的条目数。 |
| `jmqx_retained_rejected_too_large` | 因载荷超过 `maxPayloadBytes` 而拒绝的条目数。 |

建议对 `rate(jmqx_retained_evicted[5m]) > 0` 或 `rate(jmqx_retained_rejected_capacity[5m]) > 0` 配置告警——这通常意味着设备在往无限增长的动态主题上设置了 `retain=true`。

## 生产注意事项与相关文档 {#gotchas}

- **避免高基数保留主题**：切勿在事件型动态主题（如 `logs/{deviceId}/{timestamp}`）上设置 `retain=true`，否则会迅速耗尽内存与 `1,000,000` 条 / `1 GiB` 磁盘配额并触发持续淘汰。
- **`evict_lru` 会同步淘汰磁盘数据**：触及 `maxPersistedEntries` 或 `maxPersistedBytes` 时，`evict_lru` 会从磁盘 `cf_retained` 中删除最久未用的条目，而非仅清理内存。若保留消息承载不可丢失的关键控制状态，请改用 `reject_new`。
- **上线 ACL 时的遗嘱拒绝风险**：启用 ACL 后，若设备仅对遥测主题拥有 `PUBLISH` 权限而遗漏了遗嘱主题，会在 `CONNECT` 阶段直接收到 `0x87` / `5` 失败。
- **较短的 `Session Expiry` 会截断 `Will Delay`**：始终遵循 `min(Will Delay, Session Expiry)`。例如 `Will Delay = 60s` 但 `Session Expiry = 10s` 时，遗嘱会在 `10s` 会话过期时立即触发。

**相关文档：** [客户端与会话](../domain-model/client-and-session.md) · [消息与 QoS](../domain-model/message-and-qos.md) · [持久化与耐久性](./persistence-and-durability.md) · [授权（ACL）与黑名单](./authorization.md) · [可观测性与控制台](../deployment-and-ops/observability-and-console.md)
