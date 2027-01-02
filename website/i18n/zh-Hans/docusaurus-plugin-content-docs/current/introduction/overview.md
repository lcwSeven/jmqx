---
sidebar_position: 1
title: "概览与系统架构"
description: "一文看懂 JMQX 是什么、为什么选择它、一条消息如何流转、用日常比喻理解核心概念，以及如何在 30 秒内启动体验。"
---

## JMQX 是什么？

JMQX 是一款使用 Java 编写的开源 **MQTT 消息中心**，专为实时物联网和设备互联场景设计。它就像一座可靠的智能邮局分拣中心，把**传感器、智能设备、车辆、手机/网页应用以及后端服务**连接在一起——通过标准的 MQTT 3.1.1 与 MQTT 5.0 协议实时接收消息，并瞬间投递给需要它的接收方。

你可以先在边缘服务器或本地电脑上以单个应用启动它，等设备规模增长后，再平滑扩展为容错的多节点集群——全程无需提前搭建外部数据库或缓存服务。

<DocDiagram name="overview-big-picture" />

## 为什么选择 JMQX？ {#what-problem}

很多团队在使用 MQTT 时常常左右为难：轻量单机服务难以扩展，而重型分布式集群又依赖一堆外部组件、运维门槛很高。JMQX 在开箱即用的简单性与生产级可靠性之间取得了平衡：

| 核心优势 | 给团队带来的价值 |
| --- | --- |
| **纯 Java，团队容易掌控** | 基于现代 Java 构建，Java 与后端团队可以直接用熟悉的工具部署、排查、调优和扩展，不必把它当成黑盒。 |
| **无需外部数据库，开箱即用** | 设备状态、离线消息、规则和控制台配置都内置保存在 JMQX 内部。一个容器或一个 JAR 包就能启动，非常适合边缘和离线网络。 |
| **从单机边缘到弹性集群平滑演进** | 开发和小规模站点用单节点即可；需要高可用时升级到 3 节点集群；设备连接量增长时随时增加工作节点扩容。 |
| **内置控制台、追踪与 SQL 规则** | 自带可视化管理面板、按设备实时报文追踪、SQL 数据路由（可转发至 Webhook、Kafka、RocketMQ 和数据库）、Prometheus 指标以及简洁的 Java 插件接口。 |

:::tip[什么时候不建议单独使用 JMQX]
JMQX 专注于实时设备消息接入与分发。如果你需要通用的企业级任务队列（AMQP）或 TB 级长周期事件日志存储，建议将 JMQX 作为设备接入层，再通过内置规则或消息桥接把数据转发到 **Kafka** 或 **RocketMQ**。参见[数据集成](../features/data-integration.md)。
:::

## 一条消息如何流转（5 个简单步骤） {#message-lifecycle}

当设备向 JMQX 发送消息时，消息会依次经过五个解耦步骤，确保慢速的外部系统不会拖慢在线设备：

<DocDiagram name="message-lifecycle" />

1. **连接与验证** — 设备或应用通过 MQTT TCP（`1883`）、TLS（`8883`）、WebSocket（`8083`）或安全 WebSocket（`8084`）接入。JMQX 按你配置的认证方式（内置账号、数据库、Redis、HTTP 接口、文件，或开发测试时的开放模式）校验身份，并在同设备 ID 重连时安全替换旧连接。
2. **安全检查** — 在转发消息前，JMQX 会检查限流规则、禁止客户端写入内部系统频道，并确认该设备拥有对应主题的发布权限。
3. **规则引擎** — 已启用的 SQL 规则会实时筛选、转换和提取消息内容（例如：仅当 `temperature > 80` 时触发告警）。
4. **智能投递** — JMQX 会立刻把消息投递给匹配的订阅者——无论对方连在当前节点、集群中的另一台节点，还是暂时离线（离线消息会安全暂存，等重连后补发）。
5. **转发到业务系统** — 命中的规则动作与数据桥接会异步将消息发送给 Kafka、RocketMQ、数据库、HTTP Webhook 或自定义 Java 插件。

想进一步了解路由、存储和集群转发的底层工程细节？可继续阅读[领域模型概览](../domain-model/overview.md)与[集群拓扑](../domain-model/cluster-topology.md)。

## 核心概念一览 {#core-concepts}

如果你是首次接触 MQTT 或 JMQX，掌握下面八个概念就足够开始设计你的第一个系统：

| 概念 | 日常比喻 | 作用说明 | 深入阅读 |
| --- | --- | --- | --- |
| **发布 / 订阅（Pub/Sub）** | 广播电台或订阅报纸 | 发送方只管发布更新，无需关心谁在收听；接收方只订阅自己关心的内容。 | [主题与订阅](../domain-model/topic-and-subscription.md) |
| **主题（Topic）** | 文件夹路径（`factory/line-1/temp`） | 用斜杠分隔的消息地址，支持通配符筛选（`+` 匹配单层，`#` 匹配多层）。 | [主题与订阅](../domain-model/topic-and-subscription.md) |
| **QoS 0 / 1 / 2** | 平信 / 挂号信 / 签名回执 | 三级投递保障：**0**（最多一次，最快）、**1**（至少一次）、**2**（恰好一次，适合关键指令）。 | [消息与 QoS](../domain-model/message-and-qos.md) |
| **会话（Session）** | 记住未读消息的聊天账号 | 记录设备的订阅关系，在设备离线期间暂存未读的 QoS 1/2 消息，重连后自动补发。 | [客户端与会话](../domain-model/client-and-session.md) |
| **保留消息（Retained Message）** | 公告栏置顶通知 | 某个主题上保存的最新状态；新订阅者一上线就能立刻收到它。 | [消息与 QoS](../domain-model/message-and-qos.md) |
| **遗嘱消息（LWT）** | 入住时留下的紧急通知 | 设备连接时提前登记好的消息；一旦设备异常掉线（如断电），JMQX 会自动代为广播。 | [客户端与会话](../domain-model/client-and-session.md) |
| **共享订阅（Shared Subscription）** | 银行柜台叫号 | 把消息均匀分配给一组后端处理程序，每条消息只处理一次，避免重复消费。 | [主题与订阅](../domain-model/topic-and-subscription.md) |
| **Core 与 Replicant 节点** | 指挥中心 + 前线窗口 | **Core** 节点（奇数台）负责集群状态与故障切换；**Replicant** 节点负责承接越来越多的设备连接，扩容时无需增加投票开销。 | [集群拓扑](../domain-model/cluster-topology.md) |

## 部署演进路径与 30 秒快速启动 {#quick-start}

从小规模起步，只在需要更高可用性或更大连接量时再扩展：

| 阶段 | 部署形态 | 容错能力 | 适用场景 |
| --- | --- | --- | --- |
| **单节点** | `1` 台 Core 节点（兼做设备接入） | 重启后数据不丢失 | 本地开发、CI、边缘网关、小规模站点 |
| **3 节点高可用** | `3` 台 Core 节点（兼做设备接入） | 可容忍 `1` 台节点故障 | 需要高可用的生产业务 |
| **弹性集群** | `3` 或 `5` 台 Core + `N` 台 Replicant | 可容忍 `1`（3-Core）或 `2`（5-Core）台 Core 故障；Replicant 独立扩缩容 | 大规模物联网设备集群、高扇出、Kubernetes 自动扩缩容 |

### 使用 Docker 启动

```bash title="使用 Docker 启动单节点 JMQX"
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0

# 查看首次启动自动生成的管理员密码
docker logs jmqx | grep -i password
```

### 使用 Fat JAR 启动（JDK 25）

```bash title="运行独立 JAR 并检查就绪状态"
java -jar jmqx-app.jar

# 确认节点已就绪
curl -i http://127.0.0.1:18081/readyz
```

在浏览器打开 **`http://127.0.0.1:18081/admin/`** 即可访问内置管理控制台。生产环境 JVM 参数、Docker Compose 编排与 Helm 部署方式请参见[安装与启动](../quick-start/installation.mdx)。

:::note[首次启动控制台密码与默认设置]
- 在全新数据目录下首次启动时，JMQX 会将出厂默认密码（`public`）自动替换为随机密码，并在 `WARN` 日志中打印**一次**。如需自行指定初始密码，可在首次启动时传入 `-Djmqx.admin.auth.password=<secret>`。
- 默认监听端口：MQTT TCP `1883`、MQTTS `8883`（TLS，默认关闭）、WebSocket `8083`（`/mqtt`）、WSS `8084`（TLS，默认关闭），以及管理控制台 / REST API `18081`（JAR 模式默认绑定 `127.0.0.1`，Docker 镜像绑定 `0.0.0.0`）。
- 预构建 JAR 支持 glibc Linux（`amd64` / `arm64`）、macOS 与 Windows；Docker 容器默认以非 root 用户 uid `1000` 运行。
:::

## 下一步 {#constraints}

| 模块 | 推荐阅读 |
| --- | --- |
| **协议支持** | [MQTT 3.1.1 与 5.0 协议支持](./protocol-support.md) · [发布历史与升级指南](./release-and-upgrade.md) |
| **快速开始** | [下载与获取](../quick-start/download.md) · [安装与启动](../quick-start/installation.mdx) · [客户端接入](../quick-start/connect-clients.mdx) · [端到端实战教程](../quick-start/end-to-end-tutorial.mdx) |
| **领域模型** | [领域模型概览](../domain-model/overview.md) · [客户端与会话](../domain-model/client-and-session.md) · [主题与订阅](../domain-model/topic-and-subscription.md) · [消息与 QoS](../domain-model/message-and-qos.md) |
| **集群拓扑** | [Core 与 Replicant 集群拓扑](../domain-model/cluster-topology.md) |
| **功能特性** | [身份认证](../features/authentication.md) · [访问控制（ACL）](../features/authorization.md) · [SQL 规则引擎](../features/rule-engine.md) · [数据集成](../features/data-integration.md) · [SPI 插件](../features/spi-plugins.md) |
| **部署与运维** | [集群部署](../deployment-and-ops/cluster-deployment.md) · [Kubernetes 与 Helm](../deployment-and-ops/kubernetes-and-helm.md) · [可观测性与控制台](../deployment-and-ops/observability-and-tracing.md) · [故障演练](../deployment-and-ops/failure-drills.md) |
| **参考与 API** | [配置参考](../best-practices/configuration-reference.md) · [基准测试与调优](../best-practices/benchmarks-and-tuning.md) · [REST API（OpenAPI 3.0.3）](/api) |
