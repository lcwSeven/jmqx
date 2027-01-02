---
sidebar_position: 1
title: "主题路由、共享订阅与保留消息"
description: "了解 MQTT 主题命名与通配符规则，使用共享订阅为后端消费组做水平负载均衡，并通过保留消息让新上线客户端立即获取设备最新状态。"
---

了解 MQTT 主题命名与通配符规则，使用共享订阅为后端消费组做水平负载均衡，并通过保留消息让新上线客户端立即获取设备最新状态。

## 主题结构与通配符（`+`、`#`） {#route-two-tier}

MQTT 主题是以斜杠 `/` 分隔的 UTF-8 层级字符串，大小写敏感，发布消息时不能包含通配符；订阅端则可以使用两种通配符一次匹配多个主题：

| 通配符 | 含义 | 示例订阅 | 匹配示例 |
| --- | --- | --- | --- |
| 无（精确主题） | 只匹配完全相同的主题 | `factory/line1/temp` | 匹配 `factory/line1/temp`，不匹配 `factory/line1/humidity` |
| `+`（单层通配符） | 匹配任意**单个**层级 | `factory/+/temp` | 匹配 `factory/line1/temp`、`factory/line2/temp`，不匹配 `factory/line1/a/temp` |
| `#`（多层通配符） | 匹配当前层级及其下**所有**子层级，必须位于主题末尾 | `factory/line1/#` | 匹配 `factory/line1`、`factory/line1/temp`、`factory/line1/a/b` |

普通订阅采用扇出（广播）语义：只要订阅过滤器与消息主题匹配，每个订阅者都会收到一份独立副本。单个客户端默认最多可创建 `1000` 条订阅（`jmqx.broker.maxSubscriptionsPerClient`）。

## 主题设计实践与性能建议 {#route-zerocopy}

良好的主题结构能同时降低管理复杂度并提升投递效率：

- **从粗到细分层**：按 `{业务或租户}/{区域或产线}/{设备ID}/{消息类型}` 组织，例如 `prod/east/gw-1024/telemetry`，方便按层级做 ACL 授权和通配符订阅。
- **不要以 `/` 开头**：`/devices/01` 会额外产生一个空的根层级，容易与 `devices/01` 混淆。
- **避免高频发布到过宽泛的 `#` 订阅**：后端尽量订阅精准前缀（如 `prod/east/+/telemetry`），避免单个消费者订阅全站 `#` 导致带宽打满。
- **区分上行与下行方向**：常见做法是将状态上报放在 `devices/{id}/state`，控制指令放在 `devices/{id}/cmd`，便于设置差异化权限与 QoS。
- **将高频静态维度放进主题，动态数据放进载荷**：主题里不要塞时间戳或随机流水号，避免产生海量一次性订阅或保留消息。

## 共享订阅负载均衡（`$share/{group}/{topic}`） {#route-shared}

当后端需要多台服务共同消费同一批设备数据时，普通订阅会让每台服务收到重复消息；改用共享订阅 `$share/{group}/{topicFilter}` 后，同一组（`group`）内的消费者会以轮询方式共同分担消息，每条消息只会被组内**一个**消费者收到。

- **不同消费组互不影响**：例如 `$share/db-writers/sensors/+/data` 与 `$share/alerts/sensors/+/data` 会各自收到完整的消息流，组内再做负载均衡。
- **单组规模上限**：通过 `jmqx.shared.maxSubscribersPerGroup`（默认 `1000`）限制每个共享组最多允许加入的消费者数量。
- **慢消费者自动摘除**：如果某个消费者连续多次写入背压/不可写，次数达到 `jmqx.shared.slowConsumerStrikeThreshold`（默认 `3`）后会被自动移出调度列表，防止拖慢整个消费组。

```bash title="bash（启动两个后端消费者共享消费）"
# 消费者 A
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-a -t '$share/workers/sensors/+/data' -v

# 消费者 B
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-b -t '$share/workers/sensors/+/data' -v
```

## 保留消息（Retained Messages）与容量限制 {#route-retained}

发布消息时将 `retain=true` 设为保留消息后，JMQX 会为该主题保存最新的一条消息。之后任何新订阅匹配到该主题的客户端（除非 MQTT 5.0 订阅选项设了 `RH=2`），都会立即收到这条最新状态，无需等待设备下一次上报。

- **常见用途**：设备在线/离线状态、固件目标版本、网关最新配置快照。
- **删除保留消息**：向同一个主题发送一条载荷为空且 `retain=true` 的消息即可清除。
- **自动过期**：配合 MQTT 5.0 `Message Expiry Interval` 使用时，过期保留消息会在读取时自动清理，不会再下发给新订阅者。

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.retained.enabled` | `true` | 是否全局启用保留消息功能 |
| `jmqx.retained.maxEntries` | `100000` | 允许缓存的保留消息最大条数 |
| `jmqx.retained.maxBytes` | `268435456`（256 MB） | 保留消息占用的总字节上限 |
| `jmqx.retained.maxPayloadBytes` | `1048576`（1 MB） | 单条保留消息允许的最大载荷字节数 |
| `jmqx.retained.overflowStrategy` | `evict_lru` | 达到上限时的处理策略：`evict_lru`（淘汰最久未使用）或 `reject_new`（拒绝新增） |
