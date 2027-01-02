---
sidebar_position: 1
title: "领域模型总览"
description: "了解 JMQX 的五大核心领域抽象——客户端与会话、主题与订阅、消息与 QoS、保留/遗嘱/规则、Core/Replicant 集群——及其端到端协同关系。"
---

JMQX 围绕五大简洁、可组合的领域抽象构建核心引擎，将 MQTT 3.1/3.1.1/5.0 协议帧转化为可靠的消息投递、RocksDB 持久化存储、SQL 规则处理以及多节点集群协同。

在深入各项功能与运维指南之前，先用一句话理解这五个角色各自的职责，就能更快排查离线恢复、权限控制、投递可靠性与水平扩容问题。

## 五大核心抽象

| 领域抽象 | 通俗职责说明 | 关键运行时组件 | 深入阅读 |
| --- | --- | --- | --- |
| **客户端与会话** | 客户端是一次具体的网络连接，会话则是记住其订阅关系与未读消息的“账号”。负责身份分配、用户名兜底、过期、原子接管与离线背压。 | `ConnectProcessor`、`BrokerSessionCoordinator`、`SessionState`、`OfflineMessageQueue` | [客户端与会话](client-and-session.md) |
| **主题与订阅** | 主题像文件夹路径一样标识消息去向，订阅则通过精确路径或通配符声明会话想听哪些消息。同时负责 `$SYS/` 与 `$share/` 隔离、MQTT 5.0 选项与路由上限。 | `SubscriptionProcessor`、`MqttProtocolSupport`、路由树与共享订阅管理器 | [主题与订阅](topic-and-subscription.md) |
| **消息与 QoS** | 消息携带载荷与元数据，QoS 决定投递保障等级——发后即忘、至少一次或恰好一次。叠加时间轮重试、主题别名压缩、消息过期与请求/响应头。 | `PublishAndQosProcessor`、`BrokerInflightManager`、`BrokerTimerWheel`、`TopicAliasTable` | [消息与 QoS](message-and-qos.md) |
| **保留、遗嘱与规则** | 保留消息为新订阅者保存最新值，遗嘱负责播报异常断线，规则引擎通过 SQL 过滤或转发数据。所有持久状态共享统一的存储引擎。 | 统一 RocksDB（`cf_retained`、`cf_will`）、规则引擎流水线、外部桥接器 | [保留消息与遗嘱](../features/retained-and-will.md) · [规则引擎](../features/rule-engine.md) |
| **Core 与 Replicant 集群** | Core 组成小而稳的共识大脑管理元数据，Replicant 弹性扩容承接设备连接并直连转发消息。把低频协调与高频流量彻底解耦。 | Core（`7800`/`17800`）、Replicant、`NettyClusterMessageTransport`（`7900`）、成员租约 | [集群拓扑模型](cluster-topology.md) |

## 端到端关系图

下图展示了 MQTT 客户端、会话、订阅、消息、服务端自动化能力以及集群层在 JMQX 内部的协作路径：

<DocDiagram name="domain-model-map" />

## 数据在模型中的流转路径

设备连接并收发消息时，JMQX 将高频数据面严格留在本地内存与点对点链路中，仅将低频控制面交给共识组：

1. **绑定身份与会话**：`ConnectProcessor` 校验协议版本，解析 `clientId`（允许时自动分配 `jmqx-<uuid>`）与用户名兜底链，执行黑名单和 ACL 校验后占用会话槽位；同 `clientId` 旧连接会被原子接管。
2. **登记订阅与路由**：`SubscriptionProcessor` 校验主题过滤器、`$SYS/` 与 `$share/` 边界以及 `jmqx.broker.maxSubscriptionsPerClient`，保存 MQTT 5.0 订阅选项（`NL`、`RAP`、`RH`、`SubId`），并在集群模式下将路由变更上报 Core。
3. **按 QoS 契约投递消息**：`PublishAndQosProcessor` 执行 `maxQos` 封顶、解析 `Topic Alias`、校验发布权限、更新保留消息并触发 SQL 规则，随后直接向本地订阅者投递，或经 `7900` 端口直连转发至远端节点。
4. **吸收慢消费与离线积压**：当持久会话离线或触发 MQTT 5.0 `Receive Maximum` 流控窗口时，QoS 1/2 消息落入有界 `OfflineMessageQueue`，并在重连后安全回放。
5. **只复制拓扑、不复制载荷**：Core 节点通过 Multi-Raft 只维护低频控制面状态（路由、会话归属、规则、黑名单、租约），海量 `PUBLISH` 载荷则在 Replicant 节点之间通过条带化连接直连转发。

## 核心设计原则

- **协议保真优先**：默认遵循标准 MQTT 3.1.1 / 5.0 语义——例如全局回环抑制（`noLocalEnabled`）默认 `false`，根级通配符绝不匹配 `$` 前缀主题，MQTT 5.0 收到未知 `PUBREL` 时返回 `0x92`。
- **显式边界与背压**：所有可能无界增长的资源都有默认上限：`OfflineMessageQueue`（`1000` 条/会话）、`maxSubscriptionsPerClient`（`1000`）、`TopicAliasTable`（`64` 个/连接）、`stripesPerPeer`（`4`）及每条带 `10,000` 帧积压上限，以及飞行窗口时间轮重试上限。
- **控制面与数据面解耦**：即便在单机模式下，会话状态、路由匹配、飞行窗口与持久化依然保持清晰分层，可以平滑演进至 Multi-Raft Core + Replicant 集群。
- **统一存储引擎**：保留消息、QoS 1/2 飞行状态、遗嘱消息和离线队列共享同一个 RocksDB 实例（9 个列族共享块缓存与写缓冲区），通过 `strict`、`balanced` 或 `memory_first` 模式按需权衡可靠性与吞吐。详见 [持久化与耐久性](../features/persistence-and-durability.md)。

## 导航指南与下一步

按当前目标直接进入对应领域模型章节：

| 如果你想…… | 推荐阅读 | 关联功能 / 运维文档 |
| --- | --- | --- |
| 排查同 `clientId` 互踢、会话过期或离线消息回放 | [客户端与会话](client-and-session.md) | [限流与流控](../features/rate-limiting-and-flow-control.md) |
| 设计物联网主题层级、通配符、`$share/` 分组或 `No Local` | [主题与订阅](topic-and-subscription.md) | [共享订阅](../features/shared-subscriptions.md) |
| 理解 QoS 1/2 重试、`Topic Alias`、过期与请求/响应模式 | [消息与 QoS](message-and-qos.md) | [协议支持矩阵](../introduction/protocol-support.md) |
| 规划 Core/Replicant 规模、Raft 分片、快照或 `7800`/`7900`/`17800` 端口 | [集群拓扑模型](cluster-topology.md) | [集群部署](../deployment-and-ops/cluster-deployment.md) · [Kubernetes 与 Helm](../deployment-and-ops/kubernetes-and-helm.md) |

:::tip 第一次接触 JMQX？
建议先阅读 [客户端与会话](client-and-session.md) 与 [主题与订阅](topic-and-subscription.md)，把客户端生命周期和主题规范定好，再进一步调优 QoS 与集群拓扑。
:::
