---
sidebar_position: 3
title: "Core 与 Replicant 集群拓扑模型"
description: "理解 JMQX 如何将 Multi-Raft 状态协调（Core）与可弹性扩容的接入工作节点（Replicant）分离，并通过跨节点直连转发避免中心瓶颈。"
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

  R1 <-->|"7900 端口：跨节点消息直连"| R2
  R2 <-->|"7900 端口：跨节点消息直连"| RN

  subgraph Cores["Core 节点层（3 或 5 节点 · Multi-Raft 多数派）"]
    C1["Core-1 (Leader)<br/>元数据 · 规则 · 会话"]
    C2["Core-2 (Follower)<br/>副本与投票容错"]
    C3["Core-3 (Follower)<br/>副本与投票容错"]
  end

  R1 -.->|"7800 端口：元数据同步"| C1
  R2 -.->|"7800 端口：元数据同步"| C2
  RN -.->|"7800 端口：元数据同步"| C3

  C1 <-->|"17800 端口：Raft 共识"| C2
  C2 <-->|"17800 端口：Raft 共识"| C3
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
  R1->>R2: 跨节点直连转发 (端口 7900)
  R2->>B: 投递给订阅者
```

1. **订阅登记与同步**：设备 B 在 `Replicant-2` 发起订阅 → `Replicant-2` 通过 `7800` 端口上报 Core → Core 经 `17800` 端口完成多数派复制后，将增量路由推送给 `Replicant-1` 等所有节点。
2. **设备发布消息**：设备 A 通过 `1883 / 8883 / 8083 / 8084` 将消息发布至 `Replicant-1`。
3. **本地查路由**：`Replicant-1` 直接读取本地只读路由副本，**不绕行 Core**。
4. **跨节点直连投递**：`Replicant-1` 通过 `7900` 端口将消息直接转发给 `Replicant-2`，再推送给设备 B（本地订阅者直接在内存中投递）。

:::tip 准备部署集群？
裸机/虚拟机部署请查看 [多节点集群部署与 TLS 配置](../deployment-and-ops/cluster-deployment.md)，云原生弹性扩缩容与零中断升级请查看 [Kubernetes 与 Helm 生产部署](../deployment-and-ops/kubernetes-and-helm.md)。
:::
