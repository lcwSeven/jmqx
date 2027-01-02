---
sidebar_position: 5
title: "Core 与 Replicant 集群拓扑模型"
description: "理解 JMQX 如何将 Multi-Raft 状态协调（Core）与可弹性扩容的接入工作节点（Replicant）分离，并详解分片共识、快照压缩、Core/Replicant 同步、7900 条带化直连转发与成员租约。"
---

JMQX 采用**控制与接入分离**的集群架构：将负责状态协调的 **Core 节点**与负责承接海量设备连接的 **Replicant 节点**解耦，既确保核心多数派小而稳定，又让设备接入能力可以按流量自由水平扩展。

## 集群架构图

```mermaid
flowchart TB
  subgraph Devices["物联网设备与客户端"]
    D1["网联汽车与网关<br/>(MQTT / MQTTS)"]
    D2["工厂传感器与边缘节点<br/>(MQTT / MQTTS)"]
    D3["Web 与手机 App<br/>(WS / WSS /mqtt)"]
  end

  LB["四层负载均衡器<br/>(HAProxy / Nginx / 云 NLB / K8s Service)<br/>1883 · 8883 · 8083 · 8084"]

  D1 --> LB
  D2 --> LB
  D3 --> LB

  subgraph Replicants["Replicant 节点层（弹性接入工作节点）"]
    R1["Replicant-1<br/>本地路由副本"]
    R2["Replicant-2<br/>本地路由副本"]
    RN["Replicant-N<br/>随时扩容 / 优雅排水"]
  end

  LB --> R1
  LB --> R2
  LB --> RN

  R1 <-->|"7900 端口：直连转发 (每对节点 4 条带)"| R2
  R2 <-->|"7900 端口：直连转发 (每对节点 4 条带)"| RN

  subgraph Cores["Core 节点层（3 或 5 节点 · Multi-Raft 多数派）"]
    C1["Core-1 (Leader)<br/>元数据 · 规则 · 会话"]
    C2["Core-2 (Follower)<br/>副本与投票容错"]
    C3["Core-3 (Follower)<br/>副本与投票容错"]
  end

  R1 -.->|"7800 端口：元数据同步与重放"| C1
  R2 -.->|"7800 端口：元数据同步与重放"| C2
  RN -.->|"7800 端口：元数据同步与重放"| C3

  C1 <-->|"17800 端口：Multi-Raft 共识"| C2
  C2 <-->|"17800 端口：Multi-Raft 共识"| C3
```

## Core 与 Replicant 职责对比

| 维度 | Core 节点 | Replicant 节点 |
| --- | --- | --- |
| 推荐规模 | **3** 或 **5** 台（固定奇数多数派） | **N** 台（按设备量与流量弹性扩缩容） |
| 核心职责 | 维护全局路由表、会话唯一性、SQL 规则、黑名单、保留消息元数据与成员租约 | 承接 MQTT / MQTTS / WS / WSS 长连接、维护只读路由副本、跨节点消息直连转发 |
| 容错能力 | 3 节点容忍 1 台宕机；5 节点容忍 2 台宕机 | 单台接入节点故障不影响集群共识；负载均衡器摘流后设备重连至健康节点 |
| 推荐耐久性 | `balanced`（强合规场景可选 `strict`） | `memory_first`（最高吞吐、最低延迟） |
| 是否参与投票选主 | 是（端口 `17800`，Multi-Raft 分片） | 否 |

## 跨节点消息流转时序

假设**设备 A** 连在 `Replicant-1` 上并向 `factory/line1/temp` 发布消息，**设备 B** 连在 `Replicant-2` 上订阅了该主题：

```mermaid
sequenceDiagram
  participant A as 设备 A
  participant R1 as Replicant-1
  participant C as Core 集群 (7800/17800)
  participant R2 as Replicant-2
  participant B as 设备 B

  B->>R2: SUBSCRIBE factory/line1/temp
  R2->>C: 上报路由变更 (端口 7800)
  C-->>C: Multi-Raft 多数派复制 (端口 17800)
  C-->>R1: 推送路由增量 (端口 7800)
  A->>R1: PUBLISH factory/line1/temp
  Note over R1: 本地极速查路由（不经过 Core）
  R1->>R2: 跨节点直连转发 (端口 7900, 条带化 TCP)
  R2->>B: 投递给订阅者
```

1. **订阅登记与同步**：设备 B 在 `Replicant-2` 发起订阅 → `Replicant-2` 通过 `7800` 端口上报 Core → Core 经 `17800` 端口完成多数派复制后，将增量路由推送给 `Replicant-1` 等所有节点。
2. **设备发布消息**：设备 A 通过 `1883 / 8883 / 8083 / 8084` 将消息发布至 `Replicant-1`。
3. **本地查路由**：`Replicant-1` 直接读取本地只读路由副本，**不绕行 Core**。
4. **跨节点直连投递**：`Replicant-1` 通过 `7900` 端口将消息直接转发给 `Replicant-2`，再推送给设备 B（本地订阅者直接在内存中投递）。

## Multi-Raft 分片与快照压缩（`17800` 端口）

为避免单 Raft 组成为元数据写入瓶颈，Core 节点通过 `jmqx.cluster.raft` 将状态机拆分为多个独立分片：

- **基础共识组**：`groupId: jmqx-metadata`，选举超时 `electionTimeoutMs: 1000`。
- **分片设计**：`routeShards: 4` 将主题路由变更拆分为 4 个 Raft 组，`sessionShards: 4` 将会话归属/唯一性仲裁拆分为 4 个 Raft 组。将两者均设为 `0` 可回退至旧版单组模式。
- **周期快照压缩**：`snapshotIntervalSecs: 1800`（30 分钟）定期生成压缩状态机快照并截断历史 Raft 日志，控制磁盘占用并缩短 Core 重启恢复时间。设为 `0` 表示关闭周期快照。

:::note 版本默认值差异
`snapshotIntervalSecs: 1800` 是未发布 `master` 分支的默认值；在 **v1.2.0** 中该值默认为 `0`（关闭）。从 v1.2.0 升级时建议显式配置 `snapshotIntervalSecs: 1800`，避免 Raft 日志持续膨胀。
:::

## Core ↔ Replicant 元数据同步（`7800` 端口）

Core 节点在 `7800` 端口提供全双工多路复用 Netty RPC 服务（`core.bindHost: 0.0.0.0`、`core.port: 7800`）。Replicant 通过 `coreEndpoints` 发现 Core 节点（支持静态 `host:port` 列表与 `dns://service:port`）。

| 配置项（`jmqx.cluster.*`） | 默认值 | 说明 |
| --- | --- | --- |
| `netty.requestTimeoutMs` | `3000` | 元数据 RPC 请求超时时间 |
| `netty.reconnectBackoffMs` | `1000` | Core 链路断开后的重连退避时间 |
| `netty.ackBatchSize` | `64` | 每批合并确认的事件数 |
| `netty.ackFlushIntervalMs` | `200` | 未满批时的 ACK 最大刷出等待时间 |
| `netty.replicantMaxInFlightEvents` | `2048` | 每个 Replicant 允许的未确认推送事件窗口上限 |
| `netty.replicantPushBatchSize` | `256` | 单批推送最多打包的事件数 |
| `replay.maxEvents` | `200000` | Core 端用于补追短暂掉线 Replicant 的事件重放缓冲上限 |

当 Replicant 短暂断开后重连，如果其上次确认游标仍位于 `replay.maxEvents` 窗口内，Core 仅重放缺失的增量事件；一旦游标超出缓冲范围（或节点冷启动），Core 会下发**全量路由快照**，确保本地只读路由副本完全一致后再恢复增量推送。

## 跨节点消息转发传输（`7900` 端口）

数据面 `PUBLISH` 报文永远不会绕行 Core。节点间在 `7900` 端口上通过 `NettyClusterMessageTransport` 使用零拷贝直接 `ByteBuf` TLV 协议直连传输：

- **条带化 TCP 连接**：`message.stripesPerPeer: 4` 为每对节点建立 4 条并行 TCP 通道，在保证单条带内有序的同时消除高吞吐下的队头阻塞。
- **异步分发队列**：默认开启（`dispatch.async.enabled: true`、`queueCapacity: 100000`、`workerCount: 4`、`enqueueTimeoutMs: 2`）。
- **慢对端保护**：每条带最多积压 **`10,000` 帧**（`MAX_PENDING_PER_STRIPE = 10_000`）。当慢节点或网络分区节点停止排空时，超出上限的帧会被主动丢弃以保护发送端堆内存，并累加 **`jmqx_cluster_frames_dropped_slow_peer`**（Micrometer：`jmqx.cluster.frames.dropped_slow_peer`）。
- **动态地址解析**：`nodeEndpoints` 提供静态种子映射（如 `node-1=127.0.0.1:7900`），运行时由成员心跳自动刷新。NAT 或 Kubernetes Headless Service 环境下请设置 `message.advertiseEndpoint`。

## 成员租约与故障探测

JMQX 基于心跳租约动态管理集群成员，而非依赖僵化的静态节点清单：

| 配置项（`jmqx.cluster.*`） | 默认值 | 作用 |
| --- | --- | --- |
| `membership.enabled` | `true` | 开启成员动态注册与地址广播 |
| `membership.heartbeatIntervalMs` | `5000` | 节点心跳间隔（`5s`） |
| `membership.leaseTtlMs` | `15000` | 无心跳租约超时（`15s`，即连续错过 3 次心跳） |
| `nodeDownCleanupDelayMs` | `15000` | 判定节点失联后再等待 `15s` 才清理其全局路由 |

`15s` 的延迟清理窗口可有效吸收短暂 GC 停顿或网络抖动引发的误判；只有当节点在两个超时窗口内均未续租时，Core 才会清理孤儿路由并广播通知其余健康 Replicant。

## `cluster.yaml` 标准配置参考

来自 `jmqx-app/src/main/resources/config/cluster.yaml` 的核心配置：

```yaml
jmqx:
  node:
    id: node-1
  cluster:
    role: core
    coreEndpoints: 127.0.0.1:7800
    core:
      bindHost: 0.0.0.0
      port: 7800
    netty:
      requestTimeoutMs: 3000
      reconnectBackoffMs: 1000
      ackBatchSize: 64
      ackFlushIntervalMs: 200
      replicantMaxInFlightEvents: 2048
      replicantPushBatchSize: 256
    nodeDownCleanupDelayMs: 15000
    replay:
      maxEvents: 200000
    membership:
      enabled: true
      heartbeatIntervalMs: 5000
      leaseTtlMs: 15000
    message:
      bindHost: 0.0.0.0
      port: 7900
      stripesPerPeer: 4
      advertiseEndpoint: ""
    nodeEndpoints: node-1=127.0.0.1:7900
    dispatch:
      async:
        enabled: true
        queueCapacity: 100000
        workerCount: 4
        enqueueTimeoutMs: 2
    raft:
      groupId: jmqx-metadata
      routeShards: 4
      sessionShards: 4
      serverId: 127.0.0.1:17800
      initialConf: 127.0.0.1:17800
      dataPath: data/raft-metadata
      electionTimeoutMs: 1000
      snapshotIntervalSecs: 1800
```

## 常见误区与下一步

- **放行全部三个内部端口**：防火墙与 Kubernetes NetworkPolicy 必须放行 `7800`（Replicant → Core）、`7900`（全节点互联）和 `17800`（Core ↔ Core），且切勿将这些端口暴露给公网设备。
- **保持 Raft `initialConf` 地址一致**：Core 节点的 `raft.serverId` 与 `raft.initialConf` 必须填写多数派之间互通的地址。
- **盯紧慢对端丢帧指标**：如果 `jmqx_cluster_frames_dropped_slow_peer` 持续增长，说明对端存在网络打满、长时间 GC 停顿或 Replicant 资源不足。

:::tip 准备部署集群？
裸机/虚拟机部署请查看 [多节点集群部署与 TLS 配置](../deployment-and-ops/cluster-deployment.md)，云原生弹性扩缩容与零中断升级请查看 [Kubernetes 与 Helm 生产部署](../deployment-and-ops/kubernetes-and-helm.md)。
:::
