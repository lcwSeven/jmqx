# JMQX 概念与架构

## 1. 设计目标

JMQX 的核心目标是：

- 纯 Java 打造的高性能分布式 MQTT Broker，对 Java 工程师友好，易于维护与二次开发
- 支持插件化鉴权、桥接以及零运行时依赖 `jmqx-spi` 扩展框架
- 通过 Core/Replicant 架构支持连接规模弹性扩展
- 通过 SOFAJRaft Multi-Raft 分片（`routeShards` / `sessionShards`）保证元数据强一致，本地状态统一由嵌入式 RocksDB 持久化
- 内置 SQL 规则引擎、实时日志追踪、Prometheus/Grafana 可观测性与 OpenAPI 3.0.3 REST 接口

## 2. 关键概念

### 2.1 Core

Core 节点负责：

- 接收并提交元数据写请求（订阅注册/取消）
- 参与 Raft 选主与日志复制
- 对 Replicant 下发元数据增量事件与快照

### 2.2 Replicant

Replicant 节点负责：

- 承载海量客户端连接
- 持有本地只读全局路由副本
- 向 Core 发送元数据写请求
- 接收 Core 元数据同步流并本地应用

### 2.3 全局订阅表

全局路由结构维护：

- 普通订阅：`topicFilter -> nodeId 集合`
- 共享订阅：`sharedGroup + topicFilter -> nodeId 集合`
- 反向索引：`nodeId -> topicKey 集合`

## 3. 数据链路

## 3.1 SUBSCRIBE / UNSUBSCRIBE

1. 节点先更新本地订阅表
2. 向 Core 提交元数据命令
3. Core 通过 Raft 提交并应用
4. Core 向 Replicant 广播 EVENT
5. 全节点更新全局路由读模型

## 3.2 PUBLISH

1. 本地匹配本地路由表
2. 全局路由决定远端目标节点
3. 共享订阅采用“两级轮询”：
   - 先在节点层轮询
   - 再在节点内客户端轮询
4. 本地直接投递；远端通过集群消息通道投递

## 3.3 Replicant 重连补齐

当 Replicant 重连：

- 若 Core 缓冲中有完整增量，直接从断点继续 replay
- 若断档过大，Core 下发 RESET + Snapshot 全量重建

## 4. 一致性与可用性说明

- 元数据写路径为 `Raft-only`
- 取消了本地伪提交 fallback
- Replicant 断链后采用延迟清理策略，避免短暂抖动误删路由

## 5. 模块责任边界（全 10 个 Maven 模块）

- `jmqx-spi`：零运行时依赖扩展契约（`BrokerLifecycleHook`、`MessageBridgePlugin`、`RuleSinkPlugin`）
- `jmqx-common`：通用配置模型、指标与基础工具
- `jmqx-protocol`：MQTT 3.1.1 / 5.0 编解码、属性持久化与主题校验
- `jmqx-rule`：SQL 规则解析编译、微批异步执行与内置 Sink 抽象
- `jmqx-plugin`：Auth / ACL / Bridge / Kafka / RocketMQ / JDBC / Webhook / SPI 适配器
- `jmqx-cluster`：一致性与同步协议（SOFAJRaft Multi-Raft 分片 + Netty 多路复用）
- `jmqx-core`：Broker 核心（会话、路由、共享订阅、Retained、Will、日志追踪）
- `jmqx-transport`：原生网络接入层（`io_uring` / Epoll / KQueue / NIO）与 WebSocket
- `jmqx-bench`：端到端压测工具与 JMH 关键路径微基准（`BrokerHotPathBenchmark`）
- `jmqx-app`：装配启动、配置合并、Web 控制台、REST API v1/v2 与优雅排水

