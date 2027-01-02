---
sidebar_position: 6
title: "限流与流控"
description: "通过多层纵深防御保护 JMQX 与下游客户端：涵盖 CONNECT 与 PUBLISH 限流、MQTT 5 Receive Maximum 流控、Netty 慢消费者背压，以及共享订阅连续惩罚剔除机制。"
---

流量突增、固件异常重连风暴与慢消费者如果缺乏约束，很容易耗尽 Socket、内存与 CPU 资源。JMQX 从 TCP 握手一直到出站投递队列构建了五层纵深防御，避免单个异常客户端拖垮正常业务。

## 纵深防御架构 {#flow-control-layers}

入站连接与消息先经过准入限流保护，出站队列则针对消费缓慢的订阅端独立施加背压：

```mermaid
flowchart TD
    A["客户端 CONNECT / PUBLISH"] --> B["第 1 层: CONNECT 限流 (globalPerSecond / ipPerSecond)"]
    B -->|"拒绝"| R1["断开连接 + 记录告警日志"]
    B -->|"放行"| C["第 2 层: PUBLISH 限流 (clientId / ip)"]
    C -->|"触发限流"| R2["丢弃 / 拒绝 + 记录告警日志"]
    C -->|"放行"| D["第 3 层: MQTT 5 Receive Maximum 流控"]
    D -->|"飞行窗口已满"| Q1["暂存会话队列，等待 PUBACK / PUBCOMP 释放"]
    D -->|"有可用槽位"| E["第 4 层: Netty 高水位写缓冲背压"]
    E -->|"Channel 不可写 (QoS 0)"| R3["直接丢弃 + 累加 jmqx_broker_publish_dropped_not_writable"]
    E -->|"Channel 不可写 (QoS 1/2)"| Q2["缓冲至会话队列; onWritabilityChanged 时排空"]
    E -->|"可写"| F["投递至订阅端"]
    Q2 -->|"连续惩罚次数 >= 3"| G["第 5 层: 共享订阅慢消费者剔除"]
```

| 防护层级 | 作用范围 | 核心保护目标 | 配置位置 |
| --- | --- | --- | --- |
| **1. CONNECT 限流** | 全局与源 IP | 在鉴权与创建会话之前吸收大规模重启/重连风暴 | `jmqx.broker.rateLimit.connect.*` |
| **2. PUBLISH 限流** | 按 `clientId` 与源 IP | 限制异常高频发布端，防止单租户打满吞吐 | `jmqx.broker.rateLimit.{clientId,ip,publish}.*` |
| **3. MQTT 5 `Receive Maximum`** | 单会话（出站 QoS 1/2） | 限制单个订阅者未确认的并发飞行消息数 | MQTT 5 `CONNECT` 报文协商 |
| **4. Netty 写缓冲背压** | 单 Channel 可写性 | 当接收端 TCP 阻塞时避免直接内存/堆内存 OOM | 自动生效（QoS 0 丢弃，QoS 1/2 入队） |
| **5. 共享订阅慢消费剔除** | 共享订阅组成员 | 剔除持续阻塞的消费者，让健康成员继续消费 | `jmqx.shared.slowConsumerStrikeThreshold` |

:::note[与认证链及 QoS 语义的协同]
CONNECT 限流会在访问数据库或 HTTP 认证后端之前执行，在故障恢复期间有效保护认证服务。有关会话队列与 QoS 0/1/2 投递保证的细节，请参阅[消息投递与 QoS 语义](../domain-model/message-and-qos.md)。
:::

## 限流算法对比 {#rate-limit-algorithms}

`jmqx.broker.rateLimit.publish.strategy` 与 `jmqx.broker.rateLimit.connect.strategy` 均支持 `BrokerRateLimiter` 内置的三种按 Key 独立计数的算法：

| 算法 | 实现机制 | 突发流量行为 | 单活跃 Key 内存开销 | 适用场景 |
| --- | --- | --- | --- | --- |
| `fixed_window` *（默认）* | 按整秒（`nowMs / 1000`）维护一个计数器，跨秒边界归零。 | 跨秒边界瞬间最高可放行 `2×` 阈值 | 最低（计数器 + 时间戳） | 海量设备基数、内存预算紧张的场景 |
| `sliding_window` | 使用 `ArrayDeque<Long>` 记录最近 `1000` ms 内的请求时间戳。 | 严格平滑限流，消除跨秒边界双倍突发 | 较高（最多保存 `limitPerSecond` 个时间戳） | 严格 SLA 限流、中小阈值管控 |
| `token_bucket` | 以 `ratePerSecond` 令牌/秒持续补充，桶容量等于 `ratePerSecond`。 | 允许消耗最多 `1` 秒配额的短突发，随后匀速放行 | 低（`double` 令牌数 + 上次补充时间） | 允许周期性小批上传的遥测网关 |

算法名称不区分大小写，且会自动将 `-` 归一化为 `_`；未知值安全回退为 `fixed_window`。空闲超过 `idleSeconds` 的 Key 会在 `cleanupIntervalSeconds` 驱动的定期清扫中自动淘汰。

## 完整配置参考 {#rate-limit-config}

以下是 `config/broker.yaml` 中 `jmqx.broker.rateLimit` 的完整配置与默认值：

```yaml title="config/broker.yaml"
jmqx:
  broker:
    # Publish rate limit (per second), can be enabled by clientId and/or IP.
    rateLimit:
      # PUBLISH throttling by clientId.
      clientId:
        enabled: false
        perSecond: 0
      # PUBLISH throttling by source IP.
      ip:
        enabled: false
        perSecond: 0
      # PUBLISH limit algorithm: fixed_window / sliding_window / token_bucket.
      publish:
        strategy: fixed_window
      # CONNECT throttling for restart/reconnect storms.
      connect:
        enabled: false
        globalPerSecond: 0
        ipPerSecond: 0
        # CONNECT limit algorithm: fixed_window / sliding_window / token_bucket.
        strategy: fixed_window
      # Rate-limit state cleanup/eviction controls.
      cleanupIntervalSeconds: 60
      idleSeconds: 300
```

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.broker.rateLimit.clientId.enabled` | `false` | 是否启用按 `clientId` 的 PUBLISH 限流。仅在 `perSecond > 0` 时生效。 |
| `jmqx.broker.rateLimit.clientId.perSecond` | `0` | 单个 `clientId` 每秒允许的最大 `PUBLISH` 条数。 |
| `jmqx.broker.rateLimit.ip.enabled` | `false` | 是否启用按源 IP 的 PUBLISH 限流。仅在 `perSecond > 0` 时生效。 |
| `jmqx.broker.rateLimit.ip.perSecond` | `0` | 单个源 IP 每秒允许的最大 `PUBLISH` 条数（注意 NAT 网关共享公网 IP 的场景）。 |
| `jmqx.broker.rateLimit.publish.strategy` | `fixed_window` | PUBLISH 限流算法：`fixed_window`、`sliding_window` 或 `token_bucket`。 |
| `jmqx.broker.rateLimit.connect.enabled` | `false` | 是否启用 CONNECT 限流。`globalPerSecond > 0` 或 `ipPerSecond > 0` 时生效。 |
| `jmqx.broker.rateLimit.connect.globalPerSecond` | `0` | Broker 全局每秒允许的 `CONNECT` 次数（内部使用 `__global__` 键）。 |
| `jmqx.broker.rateLimit.connect.ipPerSecond` | `0` | 单个源 IP 每秒允许的 `CONNECT` 次数。 |
| `jmqx.broker.rateLimit.connect.strategy` | `fixed_window` | CONNECT 限流算法：`fixed_window`、`sliding_window` 或 `token_bucket`。 |
| `jmqx.broker.rateLimit.cleanupIntervalSeconds` | `60` | 定期清理过期空闲限流状态的间隔（秒）。 |
| `jmqx.broker.rateLimit.idleSeconds` | `300` | 空闲 Key 在内存中保留的最长时间（秒），超时后淘汰。 |

## 慢消费者背压与共享订阅剔除 {#backpressure}

限流负责控制入口速率，而背压机制则保护下游消费缓慢时 Broker 的内存水位：

1. **MQTT 5 `Receive Maximum` 窗口流控**：客户端在 `CONNECT` 阶段协商 `Receive Maximum` 后，`BrokerInflightManager` 会通过 `canSendOutbound` 限制出站未确认 QoS 1/2 消息的并发上限。持久会话重连恢复的飞行中消息同样计入新连接的 `Receive Maximum` 窗口。超出的消息暂存在会话队列中，每收到一个 `PUBACK` 或 `PUBCOMP` 精准释放一个槽位并补发一条待发消息。
2. **Netty 高水位可写性控制**：
   - **QoS 0**：当 `!channel.isWritable()` 时，Broker 直接丢弃出站帧，防止直接内存无限增长，同时递增指标 `jmqx_broker_publish_dropped_not_writable`（Micrometer Gauge 名称为 `jmqx.broker.publish.dropped_not_writable`）。
   - **QoS 1 / QoS 2**：消息缓冲至会话队列，不强行压入已饱和的 Socket。待 TCP 发送缓冲区排空、Netty 触发 `onWritabilityChanged` 回调后，Broker 会在对应 `EventLoop` 上调度 `drainQueuedMessages` 继续投递。
3. **共享订阅慢消费剔除**：在 `$share/<group>/<filter>` 消费组中，卡顿成员会拖慢整体吞吐。可在 `config/shared.yaml` 中配置剔除阈值：

```yaml title="config/shared.yaml"
jmqx:
  shared:
    # Maximum members in one shared group.
    maxSubscribersPerGroup: 1000
    # Slow consumer eviction threshold.
    slowConsumerStrikeThreshold: 3
```

当某个订阅成员连续累积达到 `slowConsumerStrikeThreshold` 次慢消费惩罚（默认 `3` 次），它会被移出当前共享分发组，避免队头阻塞影响健康消费节点。更多负载均衡细节请参阅[共享订阅](./shared-subscriptions.md)。

:::tip[避免 NAT 网关误限流]
如果成千上万台蜂窝或边缘设备通过同一个运营商级 NAT 出口连接，请优先启用 `clientId` 维度限流，并将 `ip.perSecond` 放宽（或关闭），避免单台异常设备把同 IP 下的正常设备一并限流。
:::

## 生产环境推荐预设 {#production-presets}

可从以下两套基线配置起步，再结合实测峰值与重连恢复目标微调：

```yaml title="预设 A：公网 IoT 设备集群（面向互联网、终端不可信）"
jmqx:
  broker:
    rateLimit:
      clientId:
        enabled: true
        perSecond: 20           # 严格限制单设备发布速率
      ip:
        enabled: true
        perSecond: 500          # 兼顾 NAT 出口同时拦截泛洪
      publish:
        strategy: sliding_window
      connect:
        enabled: true
        globalPerSecond: 1000   # 平滑故障恢复后的重连风暴
        ipPerSecond: 50
        strategy: token_bucket
      cleanupIntervalSeconds: 60
      idleSeconds: 180          # 加快临时 IP 与离线客户端状态回收
```

```yaml title="预设 B：高吞吐工业遥测（内网 VPC、聚合网关）"
jmqx:
  broker:
    rateLimit:
      clientId:
        enabled: true
        perSecond: 5000         # 为聚合网关预留高上限
      ip:
        enabled: false          # 可信内网，避免网关共享 IP 争抢
        perSecond: 0
      publish:
        strategy: token_bucket  # 平滑吸收周期性批量上报
      connect:
        enabled: true
        globalPerSecond: 2000
        ipPerSecond: 0
        strategy: fixed_window  # 最低内存与 CPU 开销
      cleanupIntervalSeconds: 60
      idleSeconds: 300
```

## 运维与可观测性 {#operations}

建议在生产监控中重点关注以下信号：

- **Prometheus / Micrometer 指标**：针对 `jmqx_broker_publish_dropped_not_writable` 持续增长配置告警，以第一时间发现因客户端 Socket 不可写导致的 QoS 0 丢包。采集配置请参阅[可观测性与管理控制台](../deployment-and-ops/observability-and-console.md)。
- **关键日志模式**：
  - `[RATE_LIMIT] connect throttled type=global|ip ...`：提示出现重连风暴或 `connect.*` 阈值过紧。
  - `[RATE_LIMIT] publish throttled type=clientId|ip ...`：用于定位异常高频发布设备或死循环脚本。
- **`sliding_window` 内存规划**：避免在数万个活跃 Key 上为 `sliding_window` 设置过高的 `perSecond`（例如 `> 10000`），因为每个 Key 都要保存时间戳 `ArrayDeque`。高吞吐网关场景优先使用 `token_bucket` 或 `fixed_window`。
- **关联文档**：监听端口、会话与 TLS 等完整配置请参阅[配置参考](../best-practices/configuration-reference.md)。
