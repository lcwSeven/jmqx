---
sidebar_position: 1
title: "共享订阅"
description: "通过 $share/{group}/{topicFilter} 在消费组之间实现消息负载均衡，涵盖两级轮询、7900 端口投递计划转发、防碰撞全局路由键与慢消费者驱逐。"
---

共享订阅（`$share/{group}/{topicFilter}`）允许多个 MQTT 消费者协作消费同一主题流。与普通订阅（每个匹配客户端都会收到一份重复副本）不同，共享订阅在**不同消费组之间独立扇出（fan-out）**，在**同一消费组内部负载均衡**。

## 核心概念与架构 {#architecture}

当消息发布到 `factory/line1/telemetry` 等主题时，JMQX 会分别投递给：

- **每一个匹配的普通订阅者**；
- **每一个匹配共享组中的唯一一名成员**（例如 `analytics` 组选一名工作节点，`archive` 组也独立选一名工作节点）。

在集群模式下，JMQX 采用**两级轮询（Two-Level Round-Robin）**：

1. **第一级（节点选择）**：在所有持有该 `(group, topicFilter)` 活跃成员的节点中，发布节点基于按字典序排列且已缓存的节点快照，通过按组独立的 `AtomicLong` 游标轮询目标节点。
2. **第二级（客户端选择）**：如果选中的是本节点，`SharedSubscriptionManager` 直接从本组本地订阅者中轮询一名成员；如果选中的是远端节点，发布节点通过 `7900` 端口发送一帧**投递计划帧（delivery-plan frame）**，由对端节点在本地自行选出一名成员——既不需要在节点间广播完整订阅表，也不会把同一负载重复转发给多个远端订阅者。

```mermaid
flowchart TB
  Pub["发布端<br/>PUBLISH factory/line1/telemetry"] --> N1["Node-1（接入节点）"]

  subgraph GroupA["共享组：analytics"]
    direction LR
    N1A1["Client A1（Node-1）"]
    N1A2["Client A2（Node-1）"]
    N2A1["Client A3（Node-2）"]
  end

  subgraph GroupB["共享组：archive"]
    direction LR
    N2B1["Client B1（Node-2）"]
  end

  N1 -->|"一级：节点轮询<br/>命中本地 -> 二级：客户端轮询"| N1A1
  N1 -.->|"端口 7900：投递计划帧<br/>(analytics, archive)"| N2["Node-2（对端节点）"]
  N2 -->|"二级：客户端轮询"| N2A1
  N2 -->|"组间独立扇出"| N2B1
```

该设计将跨节点网络开销严格限制为“每条消息对每个被选中的远端节点仅发一帧”，即便单个消费组扩展到数千名消费者亦然。

## 协议语义与边界情况 {#protocol-semantics}

### 订阅语法与校验

MQTT 5.0 共享订阅过滤器格式为：

```text
$share/{ShareName}/{filter}
```

- `{ShareName}` 必须非空，且不能包含 `/`、`+` 或 `#`。
- `{filter}` 必须是合法的 MQTT 主题过滤器（精确主题或包含 `+` / `#` 通配符）。
- **非法 `$share` 过滤器**：JMQX 会根据具体违规原因在 `SUBACK` 中返回 MQTT 5.0 原因码 `0x8F`（主题过滤器无效）或 `0x9E`（不支持共享订阅）。
- **仅限订阅的命名空间**：禁止向任何以 `$share/` 开头的主题执行 `PUBLISH`，即使是超级用户（superuser）会话也会被拒绝。

### 防碰撞全局路由键

在集群元数据中，`DefaultGlobalSubscriptionRegistry` 使用**组名长度前缀（length-prefixed）全局键**存储共享订阅：

```text
$share/<groupLength>:<group><topicFilter>
```

通过前置 `{group}` 的字符长度，彻底避免字符串拼接歧义。例如：

- 组 `a` + 过滤器 `bc` 编码为 `$share/1:abc`
- 组 `ab` + 过滤器 `c` 编码为 `$share/2:abc`

若没有长度前缀，这两种组合会碰撞为同一个键，导致消息被错误路由到无关消费组。

### 慢消费者驱逐

如果被选中的成员持续无法排空其出站 Socket 缓冲区，JMQX 会为该订阅者累加连续投递失败计数（strike）。一旦达到 `jmqx.shared.slowConsumerStrikeThreshold`（默认 `3`），该慢消费者会被移出活跃选择集，防止拖垮整个消费组。

### 投递保障与重新选择

- 每个节点的**一级**游标独立推进。由于有序节点列表仅在成员集合大小或哈希变化时重建，发布热路径无需每条消息都排序或分配集合。
- 如果一级轮询选中了本节点，但派发瞬间本地已无可用成员（例如客户端刚断开），选择器会自动顺延至候选环上的下一个节点。
- 选中成员后的会话持久化与 QoS 握手流程，请参见 [消息与 QoS](../domain-model/message-and-qos.md) 和 [客户端与会话](../domain-model/client-and-session.md)。

## 配置参考 {#configuration}

在 `config/shared.yaml` 中配置共享订阅运行时保护参数（也可通过 `-D` JVM 参数覆盖）：

```yaml title="config/shared.yaml"
jmqx:
  shared:
    # Maximum members in one shared group.
    maxSubscribersPerGroup: 1000
    # Slow consumer eviction threshold.
    slowConsumerStrikeThreshold: 3
```

| 参数 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `jmqx.shared.maxSubscribersPerGroup` | `int` | `1000` | 单节点上单个共享订阅组允许的最大并发成员数（最小值为 `1`）。 |
| `jmqx.shared.slowConsumerStrikeThreshold` | `int` | `3` | 连续慢/背压计数达到该阈值后，将该成员移出共享投递（最小值为 `1`）。 |

跨节点投递计划帧复用 `jmqx.cluster.message.*`（默认端口 `7900`）的点对点传输通道。分片连接与异步派发参数详见 [集群拓扑](../domain-model/cluster-topology.md)。

## 验证与快速示例 {#verification}

启动同组两个消费者（`workers`）以及另一个独立组的消费者（`audit`），随后发布 4 条消息：

```bash
# 终端 1 — "workers" 组成员 1
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i worker-1 \
  -t '$share/workers/factory/+/temp'

# 终端 2 — "workers" 组成员 2
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i worker-2 \
  -t '$share/workers/factory/+/temp'

# 终端 3 — 独立组 "audit"
mosquitto_sub -V mqttv5 -h 127.0.0.1 -p 1883 -i audit-1 \
  -t '$share/audit/factory/+/temp'

# 终端 4 — 发布 4 条遥测消息
for i in 1 2 3 4; do
  mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
    -t 'factory/line1/temp' -m "reading-$i"
done
```

预期结果：

- `worker-1` 和 `worker-2` 按轮询平分 4 条消息（各 `2` 条）。
- `audit-1` 属于独立消费组，会收到**全部 4 条**消息。

如需验证非法过滤器拒绝（`0x8F` / `0x9E`），可尝试订阅 `$share//factory/temp` 或 `$share/bad/group/factory/temp` 并查看返回的 `SUBACK` 原因码。

### 关键监控指标

可在 Prometheus 抓取端点关注以下转发与投递健康指标（详见 [可观测性与控制台](../deployment-and-ops/observability-and-console.md)）：

- `jmqx_cluster_forward_dispatched` — 已派发给对端节点的投递计划帧数量
- `jmqx_cluster_forward_dropped` — 因对端背压被丢弃的转发帧数量
- `jmqx_cluster_forward_queue_size` — 跨节点转发队列当前深度
- `jmqx_cluster_frames_dropped_slow_peer` — 因对端持续无法排空而丢弃的集群帧数量

## 生产注意事项与相关文档 {#gotchas}

- **不要假设全局严格交替**：每个发布节点各自维护一级游标，因此多节点并发发布时，同一远端节点在短窗口内可能连续被命中两次，整体上在统计意义收敛均衡。
- **避免高 QoS 2 扇入下的超大单组**：如果 `maxSubscribersPerGroup` 设得过大且未限制下游消费速率，一旦慢消费者触发驱逐阈值，尾延迟会显著波动。建议结合客户端 Receive Maximum 与 [限流与流控](./rate-limiting-and-flow-control.md) 使用。
- **保持组内主题过滤器一致**：同一个 `{group}` 内所有成员应订阅相同过滤器，避免混合重叠通配符增加容量规划和故障隔离复杂度。
- **保留消息语义**：将 `RETAIN=true` 与 `$share/` 组合使用前，请先阅读 [保留消息与遗嘱消息](./retained-and-will.md)。
- **ACL 授权配置**：应针对**底层 `{topicFilter}`** 授权订阅，且切勿授予对 `$share/` 的 `PUBLISH` 权限。

**相关文档：** [主题与订阅](../domain-model/topic-and-subscription.md) · [集群拓扑](../domain-model/cluster-topology.md) · [消息与 QoS](../domain-model/message-and-qos.md) · [限流与流控](./rate-limiting-and-flow-control.md) · [可观测性与控制台](../deployment-and-ops/observability-and-console.md)
