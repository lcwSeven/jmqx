---
sidebar_position: 3
title: "完整配置参考（全部 9 个 YAML 文件）"
description: "100% 与源码对齐的配置字典，完整覆盖 jmqx-app/src/main/resources/config/ 下的全部 9 个 YAML 文件、jmqx.yaml 覆盖层、JVM 系统参数及管理状态库优先级规则。"
---

JMQX 的所有配置项均从类路径下的模块化 YAML 文件加载，按固定顺序与环境覆盖层合并，并支持通过 JVM `-D` 系统属性逐项覆盖。本文已**逐键核对** `jmqx-app/src/main/resources/config/` 下的全部 9 个 YAML 文件及 `jmqx.yaml`。

## 配置优先级与覆盖层级

`JmqxConfig.loadDefault()` 按从低到高的优先级依次展开并合并 YAML 配置：

```text
1. 代码默认值（各 Java Properties 对象）
2. config/broker.yaml
3. config/security-auth.yaml
4. config/security-acl.yaml
5. config/retained.yaml
6. config/shared.yaml
7. config/cluster.yaml
8. config/admin.yaml
9. config/bridge.yaml
10. jmqx.yaml（环境覆盖层）
11. JVM 系统属性（-Dkey=value）   ← YAML 键最高优先级
```

`config/rules.yaml` 由 `DeclarativeRuleLoader` 单独加载，随后再合并通过 `-Djmqx.rules.file=<path>` 指定的外部规则文件。

:::warning 管理状态库优先级警告（仅首次启动导入！）
当 `jmqx.admin.panel.persistence.enabled=true`（默认开启）时，内置管理状态库（`data/admin-state-rocksdb`）与 `cf_admin` 规则库会在**首次启动之后**接管配置：
- **管理员密码（`jmqx.admin.auth.password`）**：**仅在首次启动时生效**。若保持出厂占位值 `public`，系统会随机生成强密码并在日志中打印一次；此后无论修改 YAML 还是传 `-D`，均以已持久化密码为准。
- **认证与授权链（`jmqx.auth.chain`、`jmqx.acl.chain`）**：仅在初始化时导入管理状态库；后续通过控制台或 `/api/v2/*` 做出的运行时变更会持久化至 RocksDB，重启后覆盖静态 YAML 默认值。
- **SQL 规则（`jmqx.rules.definitions`）**：通过 `/api/v2/rules` 写入 RocksDB `cf_admin` 的规则，其优先级高于相同 `id` 的声明式 YAML 默认规则。
:::

### 环境覆盖层示例（`jmqx.yaml`）

建议仅在 `jmqx.yaml` 中保留与当前环境相关的差异覆盖项，无需复制全部 9 个模块文件：

```yaml title="jmqx.yaml"
jmqx:
  node:
    id: node-prod-1
  cluster:
    role: core
    coreEndpoints: core-1:7800,core-2:7800,core-3:7800
  broker:
    port: 1883
    maxQos: 2
    maxSubscriptionsPerClient: 1000
    rateLimit:
      clientId:
        enabled: true
        perSecond: 300
      connect:
        enabled: true
        globalPerSecond: 200
        ipPerSecond: 20
        strategy: token_bucket
```

### 仅通过 JVM `-D` 读取的运行期属性

以下属性直接通过 `System.getProperty(...)` 读取，不经由 `JmqxConfig`：

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.transport.type` | `auto` | All | Netty 4.2 原生传输层覆盖：`auto`、`io_uring`、`epoll`、`kqueue` 或 `nio` |
| `jmqx.rules.file` | *(空)* | All | 外部声明式 SQL 规则 YAML 文件路径（在类路径 `config/rules.yaml` 之后加载） |

---

## 1. `config/broker.yaml`（监听端口、会话、TLS 与限流） {#cfg-broker}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.broker.host` | `0.0.0.0` | All | MQTT TCP 监听绑定地址 |
| `jmqx.broker.port` | `1883` | All | MQTT TCP 监听端口 |
| `jmqx.broker.bossThreads` | `1` | All | Netty acceptor（`boss`）事件循环线程数 |
| `jmqx.broker.workerThreads` | `0` | All | Netty I/O `worker` 线程数（`0` 表示 Netty 默认 `2 × CPU 核数`） |
| `jmqx.broker.readerIdleSeconds` | `120` | All | 读空闲超时（秒；`0` 表示禁用，`CONNECT` 后被 `KeepAlive × 1.5` 覆盖） |
| `jmqx.broker.maxQos` | `2` | All | Broker 支持的最大 QoS 等级（`0`、`1` 或 `2`） |
| `jmqx.broker.publish.noLocalEnabled` | `false` | All | Broker 级回环抑制（非 MQTT 标准开关；MQTT 5.0 `No Local` 订阅选项不受此影响始终生效） |
| `jmqx.broker.session.persistentExpirySeconds` | `604800` | All | MQTT 3.1.1 `cleanSession=0` 会话断线后存活秒数（`0` 表示永不过期；MQTT 5.0 遵循 `Session Expiry Interval`） |
| `jmqx.broker.maxSubscriptionsPerClient` | `1000` | All | 单客户端允许的最大主题订阅数 |
| `jmqx.broker.maxWillPayloadBytes` | `1048576` | All | 遗嘱消息载荷最大字节数（超限直接拒绝 `CONNECT`） |
| `jmqx.broker.websocket.enabled` | `true` | All | 是否启用 MQTT over WebSocket 监听 |
| `jmqx.broker.websocket.host` | `0.0.0.0` | All | WebSocket 绑定地址 |
| `jmqx.broker.websocket.port` | `8083` | All | WebSocket 监听端口 |
| `jmqx.broker.websocket.path` | `/mqtt` | All | WebSocket HTTP 升级路径 |
| `jmqx.broker.wss.enabled` | `false` | All | 是否启用 MQTT over WSS（TLS）监听 |
| `jmqx.broker.wss.host` | `0.0.0.0` | All | WSS 绑定地址 |
| `jmqx.broker.wss.port` | `8084` | All | WSS 监听端口 |
| `jmqx.broker.wss.path` | `/mqtt` | All | WSS HTTP 升级路径 |
| `jmqx.broker.mqtts.enabled` | `false` | All | 是否启用 MQTTS（TLS）监听 |
| `jmqx.broker.mqtts.host` | `0.0.0.0` | All | MQTTS 绑定地址 |
| `jmqx.broker.mqtts.port` | `8883` | All | MQTTS 监听端口 |
| `jmqx.broker.tls.certChainFile` | `""` | All | MQTTS 与 WSS 共用的 PEM 证书链文件路径 |
| `jmqx.broker.tls.privateKeyFile` | `""` | All | MQTTS 与 WSS 共用的 PEM 私钥文件路径 |
| `jmqx.broker.tls.privateKeyPassword` | `""` | All | 加密 TLS 私钥的可选口令 |
| `jmqx.broker.rateLimit.clientId.enabled` | `false` | All | 是否开启按 `clientId` 的 `PUBLISH` 限流 |
| `jmqx.broker.rateLimit.clientId.perSecond` | `0` | All | 单 `clientId` 每秒允许的 `PUBLISH` 数 |
| `jmqx.broker.rateLimit.ip.enabled` | `false` | All | 是否开启按来源 IP 的 `PUBLISH` 限流 |
| `jmqx.broker.rateLimit.ip.perSecond` | `0` | All | 单来源 IP 每秒允许的 `PUBLISH` 数 |
| `jmqx.broker.rateLimit.publish.strategy` | `fixed_window` | All | `PUBLISH` 限流算法：`fixed_window`、`sliding_window` 或 `token_bucket` |
| `jmqx.broker.rateLimit.connect.enabled` | `false` | All | 是否开启防止重启/重连风暴的 `CONNECT` 限流 |
| `jmqx.broker.rateLimit.connect.globalPerSecond` | `0` | All | 全局每秒允许的 `CONNECT` 次数 |
| `jmqx.broker.rateLimit.connect.ipPerSecond` | `0` | All | 单来源 IP 每秒允许的 `CONNECT` 次数 |
| `jmqx.broker.rateLimit.connect.strategy` | `fixed_window` | All | `CONNECT` 限流算法：`fixed_window`、`sliding_window` 或 `token_bucket` |
| `jmqx.broker.rateLimit.cleanupIntervalSeconds` | `60` | All | 清理过期限流计数桶的时间间隔（秒） |
| `jmqx.broker.rateLimit.idleSeconds` | `300` | All | 限流状态空闲多久后被回收（秒） |

---

## 2. `config/retained.yaml`（统一 RocksDB、Retained、QoS 飞行态与遗嘱） {#cfg-retained}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.storage.rocksdb.path` | `data/jmqx-rocksdb` | Core / All | 统一 9 列族 RocksDB 引擎本地数据目录 |
| `jmqx.storage.durability` | `balanced` | Core / All | 持久化策略：`strict`（每次 fsync）、`balanced`（WAL 无 fsync，默认）或 `memory_first`（QoS/遗嘱纯内存） |
| `jmqx.storage.async.enabled` | `true` | Core / All | 是否启用异步批量落盘队列 |
| `jmqx.storage.async.queueCapacity` | `20000` | Core / All | 异步持久化写队列有界容量 |
| `jmqx.storage.async.workerCount` | `2` | Core / All | 执行持久化刷盘的后台工作线程数 |
| `jmqx.storage.async.enqueueTimeoutMs` | `2` | Core / All | 异步写队列满时的背压入队超时（毫秒） |
| `jmqx.retained.enabled` | `true` | All | 全局启用或禁用 Retained 保留消息 |
| `jmqx.retained.rocksdb.path` | `data/retained-rocksdb` | Core / All | 遗留独立 Retained RocksDB 路径（仅未启用统一引擎时使用） |
| `jmqx.retained.maxEntries` | `100000` | All | Retained 内存缓存最大条数 |
| `jmqx.retained.maxBytes` | `268435456` | All | Retained 内存缓存最大总字节数（`256 MiB`） |
| `jmqx.retained.maxPayloadBytes` | `1048576` | All | 单条 Retained 消息载荷最大字节数（`1 MiB`） |
| `jmqx.retained.maxPersistedEntries` | `1000000` | Core / All | 磁盘持久化 Retained 条数上限（`0` 表示不限制） |
| `jmqx.retained.maxPersistedBytes` | `1073741824` | Core / All | 磁盘持久化 Retained 总字节上限（`1 GiB`；`0` 表示不限制） |
| `jmqx.retained.overflowStrategy` | `evict_lru` | Core / All | 内存与磁盘超限策略：`evict_lru` 或 `reject_new` |
| `jmqx.qos1.inflight.rocksdb.path` | `data/qos1-inflight-rocksdb` | Core / All | 遗留独立 QoS 1 飞行态路径（统一引擎使用 `cf_qos1`） |
| `jmqx.qos2.inflight.rocksdb.path` | `data/qos2-inflight-rocksdb` | Core / All | 遗留独立 QoS 2 飞行态路径（统一引擎使用 `cf_qos2`） |
| `jmqx.will.persist.enabled` | `true` | Core / All | 是否跨重启持久化遗嘱消息 |
| `jmqx.will.persist.rocksdb.path` | `data/will-rocksdb` | Core / All | 遗留独立遗嘱存储路径（统一引擎使用 `cf_will`） |

---

## 3. `config/shared.yaml`（共享订阅） {#cfg-shared}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.shared.maxSubscribersPerGroup` | `1000` | All | 单个 `$share/<group>/<filter>` 共享组允许的最大成员数 |
| `jmqx.shared.slowConsumerStrikeThreshold` | `3` | All | 连续慢消费告警次数达到阈值后将该成员移出派发轮询 |

---

## 4. `config/cluster.yaml`（角色、Multi-Raft、成员发现与跨节点传输） {#cfg-cluster}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.node.id` | `node-1` | All | 当前集群内唯一节点 ID |
| `jmqx.cluster.role` | `core` | All | 节点角色：`core`（Raft 元数据与持久化）或 `replicant`（客户端接入与转发） |
| `jmqx.cluster.coreEndpoints` | `127.0.0.1:7800` | All | Core 元数据种子地址列表（逗号分隔 `host:port` 或 `dns://<service>:<port>`） |
| `jmqx.cluster.core.bindHost` | `0.0.0.0` | Core | Core 元数据 RPC 服务绑定地址 |
| `jmqx.cluster.core.port` | `7800` | Core | Core 元数据 RPC 服务端口 |
| `jmqx.cluster.netty.requestTimeoutMs` | `3000` | All | 节点间全双工多路复用 RPC 请求超时（毫秒） |
| `jmqx.cluster.netty.reconnectBackoffMs` | `1000` | Replicant | 与 Core RPC 断开后的重连退避时间（毫秒） |
| `jmqx.cluster.netty.ackBatchSize` | `64` | Replicant | 增量复制 ACK 批量确认阈值 |
| `jmqx.cluster.netty.ackFlushIntervalMs` | `200` | Replicant | 增量复制 ACK 最大刷新间隔（毫秒） |
| `jmqx.cluster.netty.replicantMaxInFlightEvents` | `2048` | All | 推送至 Replicant 的未确认复制事件飞行窗口上限 |
| `jmqx.cluster.netty.replicantPushBatchSize` | `256` | Core | 单批推送至 Replicant 的复制事件数量上限 |
| `jmqx.cluster.nodeDownCleanupDelayMs` | `15000` | Core | 节点失联后触发全局路由清理前的宽限等待时间（毫秒） |
| `jmqx.cluster.replay.maxEvents` | `200000` | Core | Core 侧用于断线重连追平的回放缓冲区上限 |
| `jmqx.cluster.membership.enabled` | `true` | All | 是否启用基于租约的动态集群成员发现 |
| `jmqx.cluster.membership.heartbeatIntervalMs` | `5000` | All | 成员心跳发送间隔（毫秒） |
| `jmqx.cluster.membership.leaseTtlMs` | `15000` | Core | 成员租约 TTL（毫秒，超时未续约视为失联） |
| `jmqx.cluster.message.bindHost` | `0.0.0.0` | All | 零拷贝跨节点消息转发服务绑定地址 |
| `jmqx.cluster.message.port` | `7900` | All | 跨节点消息转发监听端口（条带连接 TLV 协议） |
| `jmqx.cluster.message.stripesPerPeer` | `4` | All | 与每个对端节点建立的并行条带连接数 |
| `jmqx.cluster.message.advertiseEndpoint` | `""` | All | NAT 或 Kubernetes DNS 场景下对外通告的 `host:port` |
| `jmqx.cluster.nodeEndpoints` | `node-1=127.0.0.1:7900` | All | 静态 `<nodeId>=<host>:<port>` 种子映射（会被心跳自动更新） |
| `jmqx.cluster.dispatch.async.enabled` | `true` | All | 是否启用异步跨节点转发工作池 |
| `jmqx.cluster.dispatch.async.queueCapacity` | `100000` | All | 跨节点转发队列有界容量 |
| `jmqx.cluster.dispatch.async.workerCount` | `4` | All | 消费跨节点转发任务的工作线程数 |
| `jmqx.cluster.dispatch.async.enqueueTimeoutMs` | `2` | All | 转发队列满时的入队超时（毫秒） |
| `jmqx.cluster.raft.groupId` | `jmqx-metadata` | Core | Multi-Raft 共识组基础 ID |
| `jmqx.cluster.raft.routeShards` | `4` | Core | 路由复制 Raft 分片数（设为 `0` 回退单组模式） |
| `jmqx.cluster.raft.sessionShards` | `4` | Core | 会话复制 Raft 分片数（设为 `0` 回退单组模式） |
| `jmqx.cluster.raft.serverId` | `127.0.0.1:17800` | Core | 当前 Core 节点的 Raft 对等通信地址（必须可路由，禁止填 `0.0.0.0`） |
| `jmqx.cluster.raft.initialConf` | `127.0.0.1:17800` | Core | 逗号分隔的初始 Raft 成员地址列表 |
| `jmqx.cluster.raft.dataPath` | `data/raft-metadata` | Core | Raft 日志、元数据与快照存储目录 |
| `jmqx.cluster.raft.electionTimeoutMs` | `1000` | Core | Leader 选举超时时间（毫秒） |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` | Core | 周期性状态机快照压缩与日志截断间隔（秒；`0` 表示禁用） |

---

## 5. `config/security-auth.yaml`（认证链与数据源） {#cfg-auth}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.auth.chain` | `""` | All | 逗号分隔的有序认证链（空表示允许所有）。参见 [认证体系](../features/authentication.md) |
| `jmqx.auth.cacheMillis` | `60000` | All | 正/负认证结果缓存 TTL（毫秒） |
| `jmqx.auth.http.method` | `POST` | All | 调用外部认证接口的 HTTP 方法 |
| `jmqx.auth.http.url` | `http://127.0.0.1:8080/auth/check` | All | 外部 HTTP 认证接口 URL |
| `jmqx.auth.http.headers` | `content-type: application/json` | All | 附带的 HTTP 请求头 |
| `jmqx.auth.http.tlsEnabled` | `false` | All | 是否启用 HTTPS 认证后端 TLS 选项 |
| `jmqx.auth.http.bodyTemplate` | `{"username":"${username}","password":"${password}"}` | All | 支持 `${username}` 与 `${password}` 占位符的 JSON 请求体模板（多行 YAML） |
| `jmqx.auth.http.poolSize` | `4` | All | HTTP 连接池大小 |
| `jmqx.auth.http.rateLimitPerSecond` | `0` | All | 对外 HTTP 认证请求限流速率（`0` 表示不限制） |
| `jmqx.auth.http.requestTimeoutMs` | `2000` | All | HTTP 请求超时时间（毫秒） |
| `jmqx.auth.http.connectTimeoutMs` | `1500` | All | HTTP 建连超时时间（毫秒） |
| `jmqx.auth.http.pipelineCount` | `2` | All | HTTP 流水线工作槽数量 |
| `jmqx.auth.builtInDatabase.accountType` | `username` | All | 内置库检索键（`username` 或 `clientId`） |
| `jmqx.auth.builtInDatabase.passwordHashAlgorithm` | `sha256` | All | 内置库密码哈希算法 |
| `jmqx.auth.builtInDatabase.saltPosition` | `suffix` | All | 盐值拼接位置（`prefix` 或 `suffix`） |
| `jmqx.auth.redis.host` | `127.0.0.1` | All | Redis 认证服务主机名 |
| `jmqx.auth.redis.port` | `6379` | All | Redis 认证服务端口 |
| `jmqx.auth.redis.password` | `""` | All | Redis 密码 |
| `jmqx.auth.redis.db` | `0` | All | Redis 逻辑库编号 |
| `jmqx.auth.redis.keyPrefix` | `jmqx:auth` | All | Redis 认证键前缀 |
| `jmqx.auth.redis.timeoutMs` | `2000` | All | Redis 命令超时（毫秒） |
| `jmqx.auth.mysql.url` | `jdbc:mysql://127.0.0.1:3306/jmqx` | All | MySQL JDBC 连接串 |
| `jmqx.auth.mysql.user` | `root` | All | MySQL 用户名 |
| `jmqx.auth.mysql.password` | `""` | All | MySQL 密码 |
| `jmqx.auth.mysql.query` | `SELECT password FROM mqtt_user WHERE username = ?` | All | 返回密码哈希的参数化 SQL |
| `jmqx.auth.mysql.pool.minIdle` | `1` | All | MySQL 连接池最小空闲连接数 |
| `jmqx.auth.mysql.pool.maxSize` | `8` | All | MySQL 连接池最大连接数 |
| `jmqx.auth.mysql.pool.connectionTimeoutMs` | `3000` | All | 获取连接超时（毫秒） |
| `jmqx.auth.mysql.pool.idleTimeoutMs` | `60000` | All | 空闲连接回收超时（毫秒） |
| `jmqx.auth.mysql.pool.maxLifetimeMs` | `600000` | All | 连接最大生命周期（毫秒） |
| `jmqx.auth.postgresql.url` | `jdbc:postgresql://127.0.0.1:5432/jmqx` | All | PostgreSQL JDBC 连接串 |
| `jmqx.auth.postgresql.user` | `postgres` | All | PostgreSQL 用户名 |
| `jmqx.auth.postgresql.password` | `""` | All | PostgreSQL 密码 |
| `jmqx.auth.postgresql.query` | `SELECT password FROM mqtt_user WHERE username = ?` | All | 返回密码哈希的参数化 SQL |
| `jmqx.auth.postgresql.pool.minIdle` | `1` | All | PostgreSQL 连接池最小空闲连接数 |
| `jmqx.auth.postgresql.pool.maxSize` | `8` | All | PostgreSQL 连接池最大连接数 |
| `jmqx.auth.postgresql.pool.connectionTimeoutMs` | `3000` | All | 获取连接超时（毫秒） |
| `jmqx.auth.postgresql.pool.idleTimeoutMs` | `60000` | All | 空闲连接回收超时（毫秒） |
| `jmqx.auth.postgresql.pool.maxLifetimeMs` | `600000` | All | 连接最大生命周期（毫秒） |

---

## 6. `config/security-acl.yaml`（ACL 授权链与数据源） {#cfg-acl}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.acl.chain` | `""` | All | 逗号分隔的有序 ACL 链（空表示允许所有）。参见 [授权与 ACL](../features/authorization.md) |
| `jmqx.acl.defaultAllow` | `false` | All | 未命中任何 ACL 规则或插件时的兜底策略 |
| `jmqx.acl.cacheMillis` | `60000` | All | 正/负 ACL 结果缓存 TTL（毫秒） |
| `jmqx.acl.http.url` | `http://127.0.0.1:8080/acl/check` | All | HTTP ACL 校验接口 URL |
| `jmqx.acl.http.timeoutMs` | `2000` | All | HTTP ACL 请求超时（毫秒） |
| `jmqx.acl.http.bodyTemplate` | `{"clientId":"${clientId}","username":"${username}","topic":"${topic}","action":"${action}"}` | All | 支持 `${clientId}`、`${username}`、`${topic}`、`${action}` 占位符的 JSON 模板（多行 YAML） |
| `jmqx.acl.redis.host` | `127.0.0.1` | All | Redis ACL 服务主机名 |
| `jmqx.acl.redis.port` | `6379` | All | Redis ACL 服务端口 |
| `jmqx.acl.redis.password` | `""` | All | Redis 密码 |
| `jmqx.acl.redis.db` | `0` | All | Redis 逻辑库编号 |
| `jmqx.acl.redis.keyPrefix` | `jmqx:acl` | All | Redis ACL 键前缀 |
| `jmqx.acl.redis.timeoutMs` | `2000` | All | Redis ACL 命令超时（毫秒） |
| `jmqx.acl.file.path` | `acl-rules.txt` | All | 文件型 ACL 规则路径 |

---

## 7. `config/rules.yaml`（声明式 SQL 规则引擎） {#cfg-rules}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.rules.enabled` | `true` | All | 全局启用或禁用 SQL 规则引擎 |
| `jmqx.rules.definitions` | `[]` | All | 声明式规则列表（含 `id`、`sql`、`enabled`、`sinks[]`）。内置 Sink `type` 支持 `republish`、`webhook`、`kafka`、`jdbc` 及自定义 SPI Sink。参见 [规则引擎](../features/rule-engine.md) |
| `jmqx.rules.file` *(JVM `-D`)* | *(空)* | All | 外部规则 YAML 文件路径，在类路径 `config/rules.yaml` 之后加载 |

---

## 8. `config/bridge.yaml`（出站消息桥接） {#cfg-bridge}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.bridge.enabled` | `false` | All | 全局启用或禁用出站消息桥接流水线。参见 [数据集成](../features/data-integration.md) |
| `jmqx.bridge.types` | `kafka,rocketmq,mysql` | All | 启用的桥接目标列表（`kafka`、`rocketmq`、`mysql`） |
| `jmqx.bridge.topicFilters` | `""` | All | 全局源 MQTT 主题过滤器（空表示所有非控制台主题） |
| `jmqx.bridge.async.enabled` | `true` | All | 是否启用异步桥接工作线程 |
| `jmqx.bridge.async.queueCapacity` | `10000` | All | 桥接派发队列有界容量 |
| `jmqx.bridge.async.workerCount` | `1` | All | 执行桥接发送的后台工作线程数 |
| `jmqx.bridge.kafka.bootstrapServers` | `127.0.0.1:9092` | All | Kafka 引导集群地址 |
| `jmqx.bridge.kafka.topic` | `jmqx-messages` | All | Kafka 目标主题 |
| `jmqx.bridge.kafka.sourceTopicFilters` | `""` | All | 可选的 Kafka 单独源主题过滤覆盖 |
| `jmqx.bridge.kafka.acks` | `"1"` | All | Kafka 生产者 `acks` 配置 |
| `jmqx.bridge.kafka.clientId` | `jmqx-bridge` | All | Kafka 生产者 `client.id` |
| `jmqx.bridge.kafka.compressionType` | `none` | All | Kafka 压缩算法（`none`、`gzip`、`snappy`、`lz4`、`zstd`） |
| `jmqx.bridge.rocketmq.nameServer` | `127.0.0.1:9876` | All | RocketMQ NameServer 地址 |
| `jmqx.bridge.rocketmq.producerGroup` | `jmqx-bridge-group` | All | RocketMQ 生产者组名 |
| `jmqx.bridge.rocketmq.topic` | `JMQX_MESSAGES` | All | RocketMQ 目标主题 |
| `jmqx.bridge.rocketmq.sourceTopicFilters` | `""` | All | 可选的 RocketMQ 单独源主题过滤覆盖 |
| `jmqx.bridge.rocketmq.syncSend` | `false` | All | 是否使用同步发送（默认异步） |
| `jmqx.bridge.rocketmq.timeoutMs` | `3000` | All | RocketMQ 发送超时（毫秒） |
| `jmqx.bridge.mysql.driver` | `""` | All | 可选的显式 JDBC 驱动类名 |
| `jmqx.bridge.mysql.url` | `jdbc:mysql://127.0.0.1:3306/jmqx` | All | MySQL JDBC 连接串 |
| `jmqx.bridge.mysql.user` | `root` | All | MySQL 用户名 |
| `jmqx.bridge.mysql.password` | `""` | All | MySQL 密码 |
| `jmqx.bridge.mysql.table` | `jmqx_bridge_message` | All | 目标 MySQL 表名 |
| `jmqx.bridge.mysql.sourceTopicFilters` | `""` | All | 可选的 MySQL 单独源主题过滤覆盖 |
| `jmqx.bridge.mysql.autoCreateTable` | `true` | All | 表不存在时是否自动建表 |
| `jmqx.bridge.mysql.pool.minIdle` | `1` | All | MySQL 连接池最小空闲连接数 |
| `jmqx.bridge.mysql.pool.maxSize` | `8` | All | MySQL 连接池最大连接数 |
| `jmqx.bridge.mysql.pool.connectionTimeoutMs` | `3000` | All | 获取连接超时（毫秒） |
| `jmqx.bridge.mysql.pool.idleTimeoutMs` | `60000` | All | 空闲连接回收超时（毫秒） |
| `jmqx.bridge.mysql.pool.maxLifetimeMs` | `600000` | All | 连接最大生命周期（毫秒） |

---

## 9. `config/admin.yaml`（管理控制台、认证、TLS 与节点上报） {#cfg-admin}

| 配置键 | 默认值 | 适用范围 | 说明 |
| --- | --- | --- | --- |
| `jmqx.admin.auth.username` | `admin` | All | 初始管理员用户名 |
| `jmqx.admin.auth.password` | `public` *（首次启动自动轮换）* | All | 仅首次启动生效的引导密码；保持 `public` 将生成随机密码并在日志中打印一次，之后以持久化密码为准 |
| `jmqx.admin.auth.role` | `super_admin` | All | 默认管理员角色 |
| `jmqx.admin.enabled` | `false` | All | 是否启用 Broker → 集中式管理后台的数据上报 |
| `jmqx.admin.url` | `http://127.0.0.1:18081` | All | 集中式管理接收端地址（所有节点指向同一地址即可聚合集群视图） |
| `jmqx.admin.clusterId` | `default` | All | 上报至管理后台的集群 ID |
| `jmqx.admin.nodeIp` | `""` | All | 可选的固定上报节点 IP（空表示自动探测） |
| `jmqx.admin.http.connectTimeoutMs` | `1500` | All | 上报管理后台的 HTTP 建连超时（毫秒） |
| `jmqx.admin.http.requestTimeoutMs` | `3000` | All | 上报管理后台的 HTTP 请求超时（毫秒） |
| `jmqx.admin.metrics.intervalMs` | `5000` | All | 周期性指标推送间隔（毫秒） |
| `jmqx.admin.dashboard.publishIntervalMs` | `2000` | All | 周期性仪表盘快照推送间隔（毫秒） |
| `jmqx.admin.panel.enabled` | `true` | All | 是否在 `jmqx-app` 进程内启动内置管理控制台 |
| `jmqx.admin.panel.host` | `127.0.0.1` | All | 控制台监听地址（默认仅回环；Docker/Helm 显式设为 `0.0.0.0`） |
| `jmqx.admin.panel.port` | `18081` | All | 管理控制台、REST API v2、`/readyz` 与 `/metrics` 端口 |
| `jmqx.admin.panel.basePath` | `/admin` | All | 内置控制台 UI 基础路径 |
| `jmqx.admin.panel.backendUrl` | `http://127.0.0.1:18080` | All | 兼容旧版的后端服务 URL |
| `jmqx.admin.panel.tls.enabled` | `false` | All | 是否为管理控制台端口启用 HTTPS |
| `jmqx.admin.panel.tls.certChainFile` | `""` | All | 控制台 TLS PEM 证书链路径 |
| `jmqx.admin.panel.tls.privateKeyFile` | `""` | All | 控制台 TLS PEM 私钥路径 |
| `jmqx.admin.panel.tls.privateKeyPassword` | `""` | All | 控制台 TLS 私钥的可选口令 |
| `jmqx.admin.panel.session.idleTimeoutSeconds` | `1800` | All | 不透明 Bearer 登录令牌空闲超时（秒；令牌仅存内存） |
| `jmqx.admin.panel.session.absoluteTimeoutSeconds` | `43200` | All | 登录会话最长绝对有效期（秒） |
| `jmqx.admin.panel.session.maxSessions` | `100` | All | 最大并发控制台会话数 |
| `jmqx.admin.panel.login.maxFailures` | `5` | All | 触发单 IP 锁定的连续登录失败次数（含 HTTP Basic） |
| `jmqx.admin.panel.login.windowSeconds` | `60` | All | 登录失败统计窗口（秒） |
| `jmqx.admin.panel.login.baseLockSeconds` | `30` | All | 初始锁定时长（秒） |
| `jmqx.admin.panel.login.maxLockSeconds` | `600` | All | 指数退避锁定上限（秒） |
| `jmqx.admin.panel.internalToken` | `""` | All | 供节点间上报调用 `/api/v1/internal/*` 的共享密钥（请求头 `X-Jmqx-Internal-Token`；留空禁用） |
| `jmqx.admin.panel.maxRequestBodyBytes` | `1048576` | All | 允许的最大 HTTP 请求体字节数（`1 MiB`；超限返回 HTTP `413`） |
| `jmqx.admin.panel.persistence.enabled` | `true` | All | 是否将管理状态（密码、认证/ACL 链、集群信息）持久化至本地 RocksDB |
| `jmqx.admin.panel.persistence.rocksdb.path` | `data/admin-state-rocksdb` | All | 内置管理状态库 RocksDB 存储目录 |

:::tip 查看与热更新运行时配置
如需免重启查看运行中节点状态或安全更新动态配置，请使用 [管理控制台](../deployment-and-ops/admin-console.md) 或参考 [REST API 参考](/api)。
:::
