---
sidebar_position: 2
title: "完整配置项参考（全 9 个 YAML）"
description: "覆盖优先级：JVM -D > jmqx.yaml（覆盖层） > config/*.yaml（模块默认） > 代码默认值。以下参数全部核对自项目源码默认 YAML，方便运维按需调整。"
---

覆盖优先级：JVM -D > jmqx.yaml（覆盖层） > config/*.yaml（模块默认） > 代码默认值。以下参数全部核对自项目源码默认 YAML，方便运维按需调整。

## 1. `config/broker.yaml`（网络、TLS 与限流） {#cfg-broker}

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.transport.type` | `auto` | 网络传输模式：`auto / io_uring / epoll / kqueue / nio` |
| `jmqx.broker.host` / `port` | `0.0.0.0` / `1883` | MQTT TCP 监听地址与端口 |
| `jmqx.broker.bossThreads` / `workerThreads` | `1` / `0` | 建连与 I/O 工作线程数（`0` 表示默认 CPU×2） |
| `jmqx.broker.readerIdleSeconds` | `120` | 默认读空闲超时（MQTT 连接建立后按 KeepAlive×1.5 覆盖） |
| `jmqx.broker.maxQos` | `2` | Broker 支持的最高 QoS（0/1/2） |
| `jmqx.broker.publish.noLocalEnabled` | `false` | 全局回环抑制开关（非 MQTT 标准行为）；MQTT 5 的 No Local 订阅选项始终生效，不受此项影响 |
| `jmqx.broker.maxSubscriptionsPerClient` | `1000` | 单客户端最大订阅数量 |
| `jmqx.broker.maxWillPayloadBytes` | `1048576` | 遗嘱消息载荷最大字节数（1 MB） |
| `jmqx.broker.websocket.enabled` / `port` / `path` | `true` / `8083` / `/mqtt` | WebSocket 接入开关、端口与路径 |
| `jmqx.broker.mqtts.enabled` / `port` | `false` / `8883` | MQTTS (TLS) 开关与端口 |
| `jmqx.broker.wss.enabled` / `port` / `path` | `false` / `8084` / `/mqtt` | WSS (TLS) 开关、端口与路径 |
| `jmqx.broker.tls.certChainFile` / `privateKeyFile` | 空 | MQTTS/WSS 共用的 PEM 证书链与私钥路径 |
| `jmqx.broker.rateLimit.clientId.enabled` / `perSecond` | `false` / `0` | 按 clientId 限制每秒发布速率 |
| `jmqx.broker.rateLimit.ip.enabled` / `perSecond` | `false` / `0` | 按来源 IP 限制每秒发布速率 |
| `jmqx.broker.rateLimit.publish.strategy` | `fixed_window` | 发布限流算法：`fixed_window / sliding_window / token_bucket` |
| `jmqx.broker.rateLimit.connect.enabled` / `globalPerSecond` / `ipPerSecond` | `false` / `0` / `0` | 防止重连风暴的全局及单 IP CONNECT 限流 |
| `jmqx.broker.rateLimit.cleanupIntervalSeconds` / `idleSeconds` | `60` / `300` | 过期限流计数清理周期与空闲阈值（秒） |

## 2. `config/retained.yaml` & `shared.yaml`（持久化存储与共享订阅） {#cfg-storage}

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.storage.rocksdb.path` | `data/jmqx-rocksdb` | Broker 本地持久化存储目录 |
| `jmqx.storage.durability` | `balanced` | 落盘策略：`strict`（每次写入刷盘）/ `balanced`（默认）/ `memory_first`（吞吐优先） |
| `jmqx.storage.async.enabled` / `queueCapacity` / `workerCount` | `true` / `20000` / `2` | 异步持久化写入队列开关、容量与工作线程数 |
| `jmqx.retained.enabled` | `true` | 是否启用 Retained 保留消息 |
| `jmqx.retained.maxEntries` / `maxBytes` / `maxPayloadBytes` | `100000` / `256MB` / `1MB` | 保留消息总条数、总内存与单条载荷上限 |
| `jmqx.retained.overflowStrategy` | `evict_lru` | 达到上限后的策略：`evict_lru`（淘汰最久未用）/ `reject_new`（拒绝写入） |
| `jmqx.will.persist.enabled` | `true` | 在磁盘上持久化遗嘱消息，确保进程重启后不丢失 |
| `jmqx.shared.maxSubscribersPerGroup` | `1000` | 单个共享订阅组允许的最大订阅者数量 |
| `jmqx.shared.slowConsumerStrikeThreshold` | `3` | 慢消费者连续触发背压后被剔除的阈值 |

## 3. `config/cluster.yaml`（集群、状态复制与成员发现） {#cfg-cluster}

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.node.id` | `node-1` | 集群内唯一节点 ID |
| `jmqx.cluster.role` | `core` | 节点角色：`core`（管理状态与持久化）或 `replicant`（专注接入与转发） |
| `jmqx.cluster.coreEndpoints` | `127.0.0.1:7800` | Core 节点种子地址列表（支持 `dns://service:port`） |
| `jmqx.cluster.core.bindHost` / `port` | `0.0.0.0` / `7800` | Core 节点集群元数据通信监听地址与端口 |
| `jmqx.cluster.netty.requestTimeoutMs` / `reconnectBackoffMs` | `3000` / `1000` | 节点间请求超时与断线重连退避时间（ms） |
| `jmqx.cluster.netty.ackBatchSize` / `ackFlushIntervalMs` | `64` / `200` | 增量状态同步的确认批大小与刷新间隔（ms） |
| `jmqx.cluster.netty.replicantMaxInFlightEvents` / `PushBatchSize` | `2048` / `256` | 状态同步流控在途窗口与单批推送上限 |
| `jmqx.cluster.nodeDownCleanupDelayMs` | `15000` | 节点失联后延迟清理其订阅路由的宽限时间（ms） |
| `jmqx.cluster.replay.maxEvents` | `200000` | 节点重连时用于补齐元数据的缓冲事件上限 |
| `jmqx.cluster.membership.enabled` / `heartbeatIntervalMs` / `leaseTtlMs` | `true` / `5000` / `15000` | 动态成员发现开关、心跳间隔与租约超时（ms） |
| `jmqx.cluster.message.bindHost` / `port` / `stripesPerPeer` | `0.0.0.0` / `7900` / `4` | 消息转发监听地址与端口；`stripesPerPeer` 为向每个对等节点建立的并行连接数（按主题保序） |
| `jmqx.cluster.dispatch.async.queueCapacity` / `workerCount` | `100000` / `4` | 跨节点异步转发队列容量与工作线程数 |
| `jmqx.cluster.raft.groupId` / `routeShards` / `sessionShards` | `jmqx-metadata` / `4` / `4` | 集群状态组 ID，以及用于路由和会话复制的集群状态分区数 |
| `jmqx.cluster.raft.serverId` / `initialConf` | `127.0.0.1:17800` | 本节点集群复制通信地址与初始成员列表（不可使用 `0.0.0.0`） |
| `jmqx.cluster.raft.electionTimeoutMs` / `snapshotIntervalSecs` | `1000` / `1800` | 主节点选举超时（ms）与压缩状态机快照/日志截断周期（秒；设为 `0` 关闭周期性快照） |

## 4. `security-*.yaml`、`bridge.yaml`、`rules.yaml` 与 `admin.yaml` {#cfg-sec-rules-admin}

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.auth.chain` / `cacheMillis` | 空 / `60000` | 认证源执行顺序与内存认证缓存有效期（ms，上限 200k 条） |
| `jmqx.acl.chain` / `defaultAllow` / `cacheMillis` | 空 / `false` / `60000` | ACL 规则链顺序、默认兜底策略与内存 ACL 缓存有效期（ms，上限 500k 条） |
| `jmqx.bridge.enabled` / `types` | `false` / `kafka,rocketmq,mysql` | 传统消息桥接开关与目标类型 |
| `jmqx.rules.enabled` / `jmqx.rules.file` | `true` / 空 | 规则引擎开关与外部声明式 YAML 规则文件路径 |
| `jmqx.admin.panel.enabled` / `port` / `basePath` | `true` / `18081` / `/admin` | 管理控制台、API v2 与 `/metrics` 监控端点；默认只监听 `127.0.0.1`（`jmqx.admin.panel.host`），可用 `jmqx.admin.panel.tls.enabled` 开启 HTTPS |
| `jmqx.admin.auth.username` / `password` / `role` | `admin` / *首次启动生成* / `super_admin` | 管理员账号；口令在首次启动时随机生成并打印一次，或由 `jmqx.admin.auth.password` 指定（仅首次启动生效，之后以控制台中修改的为准） |
