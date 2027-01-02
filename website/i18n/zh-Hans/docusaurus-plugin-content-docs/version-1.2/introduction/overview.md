---
sidebar_position: 1
title: "概览与系统架构"
description: "JMQX 解决什么问题、基于 Java 25 + Netty 4.2 + 内嵌 RocksDB + Multi-Raft 的架构设计、五阶段消息生命周期、部署拓扑矩阵与核心术语表。"
---

JMQX 是一款面向云原生的分布式 MQTT 3.1.1 / MQTT 5.0 消息代理，基于 **Java 25 LTS**、**Netty 4.2**、**内嵌 RocksDB** 与 **SOFAJRaft Multi-Raft** 构建。它将集群状态协调（**Core 节点**）与客户端连接接入（**Replicant 节点**）解耦，既可以作为单机零外部依赖的二进制包部署在边缘侧，也可以平滑扩展为弹性集群，无需额外运维元数据数据库。

## 1. 解决什么问题与适用场景 {#what-problem}

许多 MQTT 落地项目常在两难之间权衡：轻量单机 Broker 难以水平扩展与协调集群状态，而重型分布式集群又引入复杂的外部依赖、高昂的内存占用和黑盒运行时行为。JMQX 通过以下四个核心差异化特性为 Java 与云原生团队提供折中之外的新选择：

| 核心特性 | 工程价值 | 最具价值的场景 |
| --- | --- | --- |
| **Java 25 LTS + Netty 4.2 原生传输** | 自动按优先级选择 `io_uring` → `epoll` → `kqueue` → `nio`（可通过 `-Djmqx.transport.type=auto\|io_uring\|epoll\|kqueue\|nio` 指定），配合分代 ZGC（`-XX:+UseZGC`）与紧凑对象头（`-XX:+UseCompactObjectHeaders`），兼顾低尾延迟与紧凑的单连接 RSS。 | 高并发 TLS / WebSocket 设备接入场景，GC 停顿与单连接内存开销直接决定容量上限。 |
| **零外部依赖的内嵌 RocksDB** | 采用单一统一 RocksDB 引擎（9 个列族共享 Block Cache 与 Write Buffer）持久化保留消息、QoS 1/2 在途状态、持久会话、遗嘱消息、规则以及控制台状态。 | 边缘网关、离线/隔离网络环境，以及不希望为 Broker 状态单独维护 Redis/MySQL 的快速生产落地。 |
| **Core / Replicant Multi-Raft 分离** | Core 节点组成容错 Multi-Raft 多数派（默认 `routeShards: 4`、`sessionShards: 4`）维护集群元数据；Replicant 节点负责终结客户端连接，并通过分片条带化的 Netty TLV 连接在节点间**点对点直连转发载荷**，不经 Core 中转。 | 需要独立扩容连接容量而不扩大 Raft 投票集群规模的多可用区部署。 |
| **内置 SQL 规则、追踪、控制台与 `jmqx-spi`** | 内置 SQL 规则引擎（重发布、Webhook、Kafka、JDBC）、异步消息桥接（Kafka、RocketMQ、MySQL）、Prometheus 指标、实时数据控制台，以及零运行时依赖的 `jmqx-spi` 扩展模块（`ServiceLoader`）。 | 希望在同一套进程内完成消息过滤、富化、可观测性与自定义生命周期/Sink 插件的平台团队。 |

:::tip[不适用的场景]
如果你需要通用的 AMQP 任务队列或 TB 级长周期事件流存储，建议将 JMQX 作为设备边缘接入与扇出层，并通过内置规则 Sink 或消息桥接将数据异步投递到 Kafka 或 RocketMQ。参见[数据集成](../features/data-integration.md)。
:::

## 2. 内部机制与五阶段消息生命周期 {#message-lifecycle}

每条经过 JMQX 的 MQTT 报文都会通过五个解耦阶段，确保慢速下游系统或跨节点对端不会阻塞客户端 I/O 线程：

```mermaid
flowchart LR
  A["1. 连接与认证 (1883/8883/8083/8084)"] --> B["2. 发布、ACL 与限流"]
  B --> C["3. SQL 规则引擎"]
  C --> D["4. 投递 (本地 / 跨节点 / 离线队列)"]
  C --> E["5. 异步 Sink 与桥接"]
  D --> F["订阅客户端 (MQTT 3.1.1 / 5.0)"]
  E --> G["Kafka / RocketMQ / JDBC / Webhook"]
```

1. **连接与认证**：客户端通过 TCP（`1883`）、MQTTS（`8883`）、WebSocket（`8083`）或 WSS（`8084`）接入。JMQX 执行连接限流与黑名单检查，按认证链校验凭证（内置数据库、Redis、HTTP、JDBC、文件或 `allow_all`），对遗嘱主题执行 `PUBLISH` ACL 校验，并在集群内注册会话——若存在同名 `clientId` 则安全接管（向旧 MQTT 5.0 连接下发 `DISCONNECT 0x8E`）。
2. **发布、ACL 与限流**：收到 `PUBLISH` 后，JMQX 解析 MQTT 5.0 Topic Alias，禁止客户端写入 `$SYS/` 与 `$share/` 前缀主题，执行按 `clientId` / 按 IP 的限流（`fixed_window`、`sliding_window` 或 `token_bucket`），并通过发布 ACL 校验后再进入路由。
3. **SQL 规则评估**：从 `rules.yaml` 或管理 API 编译的规则会与消息投递并行执行过滤、转换与 JSON 字段投影。
4. **消息投递（本地 / 跨节点 / 离线）**：路由器始终先查询本地订阅表（避免全局路由传播窗口期漏投本地），匹配精确主题、通配符以及两级轮询的 `$share/{group}/<filter>` 共享订阅；跨节点载荷通过 `7900` 端口的条带化连接直发目标节点；离线持久会话的 QoS 1/2 消息落盘 RocksDB，并在重连时严格按客户端的 MQTT 5.0 `Receive Maximum` 窗口排空。
5. **异步 Sink 与桥接**：命中的规则动作与出站桥接通过有界异步微批队列投递至 Kafka、RocketMQ、JDBC 数据库、HTTP Webhook 或自定义 `jmqx-spi` 插件，避免外部系统抖动拖慢 Broker 核心延迟。

### 部署拓扑矩阵

完整的状态复制与跨节点转发时序图请参见 [Core 与 Replicant 集群拓扑](../domain-model/cluster-topology.md)。

| 拓扑模式 | 节点组成 | 容错能力 | 适用场景 |
| --- | --- | --- | --- |
| **单节点** | `1` 个 Core 节点（兼做接入） | 无多数派高可用；通过 RocksDB 实现重启持久化 | 本地开发、CI、边缘网关、小规模部署 |
| **小型高可用集群** | `3` 个 Core 节点（兼做接入） | 容忍 `1` 个 Core 故障 | 中等连接规模且需要高可用的生产业务 |
| **大型弹性集群** | `3` 或 `5` 个 Core + `N` 个 Replicant 节点 | 容忍 `1`（3-Core）或 `2`（5-Core）个 Core 故障；Replicant 独立扩缩容 | 大规模物联网设备集群、高扇出、Kubernetes 自动扩缩容 |

### 核心术语表

| 术语 | 定义 |
| --- | --- |
| `Core Node` | Raft 投票成员（`jmqx.cluster.role: core`），持久化权威集群元数据（成员关系、全局路由、会话归属、保留消息元数据、规则与配置），也可直接承接 MQTT 客户端连接。 |
| `Replicant Node` | 非投票工作节点（`jmqx.cluster.role: replicant`），负责终结 MQTT/WS 客户端连接、维护只读同步的路由表副本，并直接向对端节点转发载荷而不经 Core 中转。 |
| `Multi-Raft Shard` | 独立的 SOFAJRaft 共识组，将路由（`routeShards: 4`）与会话（`sessionShards: 4`）元数据在 Core 节点间分片，消除单组写入瓶颈。 |
| `Retained Message` | 按主题持久化在 RocksDB（`cf_retained`）中的最新 `RETAIN=1` 消息，新订阅者上线时按 MQTT 5.0 `Retain Handling (RH)` 策略重放。 |
| `Will Message (LWT)` | 在 `CONNECT` 时注册的遗嘱消息；开启 `jmqx.will.persist.enabled=true` 时持久化至 RocksDB，在异常断连或 MQTT 5.0 `DISCONNECT 0x04` 后按 `min(Will Delay, Session Expiry)` 延迟发布。 |
| `Shared Subscription` | `$share/{group}/<filter>` 共享订阅，采用两级轮询（先跨节点轮询，再在节点内按客户端轮询）在同组消费者间均衡分发消息。 |
| `Rule Sink` | 绑定在 SQL 规则上的下游目标（republish、webhook、Kafka、JDBC 或通过 `jmqx-spi` 实现的 `RuleSinkPlugin`），以异步微批方式执行并做故障隔离。 |
| `Graceful Drain (0x8B)` | 通过 `POST /api/v2/node/drain`（或 Kubernetes `preStop`）触发的平滑摘流过程：立即将 `/readyz` 置为 `503 DRAINING`、拒绝新的 `CONNECT`，并按受控速率断开存量连接（向 MQTT 5.0 客户端下发 `DISCONNECT 0x8B`）。 |

## 3. 完整可运行配置与快速启动 {#quick-start}

以下展示 `jmqx-app/src/main/resources/config/broker.yaml` 的最小核心配置片段：

```yaml title="config/broker.yaml（核心监听配置片段）"
jmqx:
  broker:
    host: 0.0.0.0
    port: 1883
    bossThreads: 1
    workerThreads: 0
    readerIdleSeconds: 120
    maxQos: 2
    publish:
      noLocalEnabled: false
    session:
      persistentExpirySeconds: 604800
    websocket:
      enabled: true
      host: 0.0.0.0
      port: 8083
      path: /mqtt
```

使用推荐的 Java 25 GC 参数启动单节点并校验就绪探针：

```bash title="启动 JMQX 单节点并检查 /readyz"
java -Xms1g -Xmx2g \
  -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  -jar jmqx-app.jar

# 检查默认回环控制台端口的就绪探针
curl -i http://127.0.0.1:18081/readyz
# 预期返回：HTTP/1.1 200 OK
```

:::note[首次启动控制台密码]
在空数据目录下使用出厂默认密码 `public` 启动时，JMQX 会自动生成随机管理员密码，并以 `WARN` 日志打印**一次**。如需在首次启动时指定固定密码，可传入 `-Djmqx.admin.auth.password=<secret>`（仅首次启动生效）。
:::

## 4. 关键参数与可观测性指标 {#params-and-metrics}

### 核心配置参数

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.broker.port` | `1883` | MQTT TCP 监听端口（MQTTS 为 `8883`，WS 为 `8083`，WSS 为 `8084`）。 |
| `jmqx.broker.maxQos` | `2` | Broker 允许的最高 QoS 等级（`0`、`1` 或 `2`）。 |
| `jmqx.storage.rocksdb.path` | `data/jmqx-rocksdb` | 统一单引擎 RocksDB 存储路径（9 个列族）。 |
| `jmqx.storage.durability` | `balanced` | 持久化模式：`strict`（fsync）、`balanced`（WAL 不 fsync）或 `memory_first`。 |
| `jmqx.cluster.role` | `core` | 节点角色：`core` 或 `replicant`。 |
| `jmqx.cluster.raft.routeShards` / `sessionShards` | `4` / `4` | Multi-Raft 分片数量（设为 `0` 回退至单组模式）。 |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` | 压缩并经 CRC32 校验的 Raft 快照周期（`0` 表示禁用定期快照）。 |
| `jmqx.admin.panel.host` / `port` | `127.0.0.1` / `18081` | 管理控制台与 REST API 监听地址（出于安全默认绑定回环地址）。 |

### 核心 Prometheus 指标（`/metrics`）

| 指标 | 类型 | 含义 |
| --- | --- | --- |
| `jmqx_connections_active` | Gauge | 当前节点活跃的客户端 TCP/WS 连接数。 |
| `jmqx_sessions_active` | Gauge | 当前节点活跃追踪的会话数（含驻留内存的持久会话）。 |
| `jmqx_bytes_inbound` / `jmqx_bytes_outbound` | Gauge | 传输层累计入站与出站字节数。 |
| `jmqx_storage_rocksdb_write_failures` | Gauge | RocksDB 累计写入失败次数；非零代表持久化风险，应立即告警。 |
| `jmqx_cluster_members_active` | Gauge | 租约注册表中健康活跃的集群成员数。 |
| `jmqx_cluster_forward_dropped` | Gauge | 异步转发队列溢出导致丢弃的跨节点转发帧数量。 |
| `jmqx_node_draining` | Gauge | 节点正在执行平滑摘流时为 `1`，否则为 `0`。 |

## 5. 约束、运维注意事项与下一步 {#constraints}

- **平台支持（仅限 glibc）**：预构建 Fat JAR（`87 MB`）仅内置 **glibc Linux（`amd64` / `arm64`）**、**macOS** 与 **Windows** 的 RocksDB 原生库。Alpine（`musl`）、`ppc64le`、`s390x`、`riscv64` 与 32 位平台需从源码自行构建。
- **控制台监听安全**：`18081` 端口默认绑定 `127.0.0.1` 且未启用 TLS。官方 Docker 镜像与 Kubernetes 清单会显式设置为 `0.0.0.0`；如需对外部网络开放 `18081`，请务必先修改密码并开启 `jmqx.admin.panel.tls.enabled: true`。
- **Raft 多数派规模**：Core 节点数量应始终为奇数（`1`、`3` 或 `5`）。`2` 节点 Core 集群在任意单点故障时都会失去多数派，可用性反而不如单节点。
- **非 root 容器用户**：官方镜像以 uid `1000`（`jmqx`）运行，宿主机 bind mount 数据目录必须授予写权限（`chown -R 1000:1000 <data-dir>`）。

### 下一步推荐阅读

| 章节 | 文档链接 |
| --- | --- |
| **协议细节** | [MQTT 3.1.1 与 5.0 协议支持](./protocol-support.md) |
| **版本与升级** | [发布历史与升级指南](./release-and-upgrade.md) |
| **快速开始** | [下载与安装](../quick-start/download.md) · [连接客户端](../quick-start/connect-clients.mdx) |
| **集群架构** | [Core 与 Replicant 集群拓扑](../domain-model/cluster-topology.md) |
| **功能与扩展** | [认证](../features/authentication.md) · [授权](../features/authorization.md) · [SQL 规则引擎](../features/rule-engine.md) · [数据集成](../features/data-integration.md) · [SPI 插件](../features/spi-plugins.md) |
| **部署与运维** | [集群部署](../deployment-and-ops/cluster-deployment.md) · [Kubernetes 与 Helm](../deployment-and-ops/kubernetes-and-helm.md) · [可观测性与控制台](../deployment-and-ops/observability-and-tracing.md) · [故障演练](../deployment-and-ops/failure-drills.md) |
| **最佳实践与 API** | [配置参考](../best-practices/configuration-reference.md) · [基准测试与调优](../best-practices/benchmarks-and-tuning.md) · [REST API（OpenAPI 3.0.3）](/api) |
