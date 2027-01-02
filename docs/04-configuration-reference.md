# JMQX 配置项完整参考

本文档以 `jmqx-app/src/main/resources/config/*.yaml` 为默认配置基线，按功能域分组说明配置项。  
`jmqx-app/src/main/resources/jmqx.yaml` 作为覆盖层，优先级高于模块默认配置。

## 1. 配置优先级

`JVM -D` > `jmqx.yaml`（覆盖层） > `config/*.yaml`（模块默认） > 代码默认值

默认模块文件：

- `config/broker.yaml`
- `config/security-auth.yaml`
- `config/security-acl.yaml`
- `config/retained.yaml`
- `config/shared.yaml`
- `config/cluster.yaml`
- `config/admin.yaml`
- `config/bridge.yaml`

## 2. Broker 网络层

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.broker.host` | `0.0.0.0` | MQTT 监听地址 |
| `jmqx.broker.port` | `1883` | MQTT 监听端口 |
| `jmqx.broker.mqtts.enabled` | `false` | 是否启用 MQTTS |
| `jmqx.broker.mqtts.host` | `0.0.0.0` | MQTTS 监听地址 |
| `jmqx.broker.mqtts.port` | `8883` | MQTTS 监听端口 |
| `jmqx.broker.bossThreads` | `1` | Netty boss 线程数 |
| `jmqx.broker.workerThreads` | `0` | Netty worker 线程数（0 表示 Netty 默认） |
| `jmqx.broker.readerIdleSeconds` | `120` | 读空闲超时（秒，0 表示关闭） |
| `jmqx.broker.maxQos` | `2` | Broker 最大 QoS（`0/1/2`） |
| `jmqx.broker.publish.noLocalEnabled` | `false` | **全局**抑制回环：客户端一律收不到自己发布的消息，与订阅选项无关。默认关闭，因为这不符合 MQTT 规范——MQTT 5 的订阅选项 **No Local** 无论此项如何都会生效，未设置该选项的订阅以及 MQTT 3.1.1 客户端会收到自己发布的消息。仅当依赖旧行为（1.0.0 之前默认为 `true`）时才打开 |
| `jmqx.broker.session.persistentExpirySeconds` | `604800` | MQTT 3.1.1 `cleanSession=0` 会话在断开后的保留时长（秒），到点后订阅与离线队列被清除，`0` 表示永不过期。MQTT 5 会话以其 CONNECT 携带的 Session Expiry Interval 为准，不受此项影响 |
| `jmqx.broker.websocket.enabled` | `true` | 是否启用 WS |
| `jmqx.broker.websocket.host` | `0.0.0.0` | WS 监听地址 |
| `jmqx.broker.websocket.port` | `8083` | WS 监听端口 |
| `jmqx.broker.websocket.path` | `/mqtt` | WS 握手路径 |
| `jmqx.broker.wss.enabled` | `false` | 是否启用 WSS |
| `jmqx.broker.wss.host` | `0.0.0.0` | WSS 监听地址 |
| `jmqx.broker.wss.port` | `8084` | WSS 监听端口 |
| `jmqx.broker.wss.path` | `/mqtt` | WSS 握手路径 |
| `jmqx.broker.rateLimit.clientId.enabled` | `false` | 是否启用按 clientId 限流 |
| `jmqx.broker.rateLimit.clientId.perSecond` | `0` | 按 clientId 每秒 PUBLISH 限额（`0` 表示关闭） |
| `jmqx.broker.rateLimit.ip.enabled` | `false` | 是否启用按 IP 限流 |
| `jmqx.broker.rateLimit.ip.perSecond` | `0` | 按 IP 每秒 PUBLISH 限额（`0` 表示关闭） |
| `jmqx.broker.rateLimit.publish.strategy` | `fixed_window` | PUBLISH 限流策略：`fixed_window` / `sliding_window` / `token_bucket` |
| `jmqx.broker.rateLimit.connect.enabled` | `false` | 是否启用 CONNECT 限流 |
| `jmqx.broker.rateLimit.connect.globalPerSecond` | `0` | 全局每秒 CONNECT 限额（`0` 表示关闭） |
| `jmqx.broker.rateLimit.connect.ipPerSecond` | `0` | 单 IP 每秒 CONNECT 限额（`0` 表示关闭） |
| `jmqx.broker.rateLimit.connect.strategy` | `fixed_window` | CONNECT 限流策略：`fixed_window` / `sliding_window` / `token_bucket` |
| `jmqx.broker.rateLimit.cleanupIntervalSeconds` | `60` | 限流状态清理周期（秒） |
| `jmqx.broker.rateLimit.idleSeconds` | `300` | 限流键空闲清理阈值（秒） |

TLS 配置：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.broker.tls.certChainFile` | 空 | 证书链（PEM） |
| `jmqx.broker.tls.privateKeyFile` | 空 | 私钥文件（PEM） |
| `jmqx.broker.tls.privateKeyPassword` | 空 | 私钥密码 |

## 3. Retained 存储

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.retained.enabled` | `true` | 是否启用 Retained |
| `jmqx.retained.rocksdb.path` | `data/retained-rocksdb` | RocksDB 路径 |
| `jmqx.retained.maxEntries` | `100000` | 最大热缓存条数 |
| `jmqx.retained.maxBytes` | `268435456` | 最大热缓存字节数 |
| `jmqx.retained.maxPersistedEntries` | `1000000` | 落盘（RocksDB）的最大 retained 条数，`0` 表示不限制 |
| `jmqx.retained.maxPersistedBytes` | `1073741824` | 落盘的最大 retained 字节数，`0` 表示不限制 |
| `jmqx.retained.maxPayloadBytes` | `1048576` | 单条 payload 最大字节数 |
| `jmqx.retained.overflowStrategy` | `evict_lru` | 超限策略：`evict_lru` / `reject_new`。热缓存与落盘上限共用：`evict_lru` 会把最久未使用的 retained 消息从磁盘上删除，`reject_new` 拒绝新消息（已有主题的更新不受条数上限影响） |

## 4. 共享订阅

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.shared.maxSubscribersPerGroup` | `1000` | 每个共享组最大订阅者数 |
| `jmqx.shared.slowConsumerStrikeThreshold` | `3` | 慢消费者剔除阈值 |

## 5. 集群配置（Raft-only）

通用：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.cluster.role` | `core` | 角色：`core` / `replicant` |
| `jmqx.cluster.coreEndpoints` | `127.0.0.1:7800` | Core 元数据地址列表（逗号分隔） |

Core 监听：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.cluster.core.bindHost` | `0.0.0.0` | Core 元数据服务监听地址 |
| `jmqx.cluster.core.port` | `7800` | Core 元数据服务端口 |

Replicant 与同步：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.cluster.netty.requestTimeoutMs` | `3000` | 元数据写请求超时 |
| `jmqx.cluster.netty.reconnectBackoffMs` | `1000` | 重连退避（毫秒） |
| `jmqx.cluster.netty.ackBatchSize` | `64` | ACK 批量阈值 |
| `jmqx.cluster.netty.ackFlushIntervalMs` | `200` | ACK 刷盘间隔（毫秒） |
| `jmqx.cluster.netty.replicantMaxInFlightEvents` | `2048` | Core 对单 Replicant 最大未 ACK 窗口 |
| `jmqx.cluster.netty.replicantPushBatchSize` | `256` | Core 单次推送上限 |
| `jmqx.cluster.nodeDownCleanupDelayMs` | `15000` | Replicant 断链后延迟清理窗口（毫秒） |
| `jmqx.cluster.replay.maxEvents` | `200000` | Core 重放缓冲上限 |

跨节点消息转发：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.cluster.message.bindHost` | `0.0.0.0` | 节点间消息监听地址 |
| `jmqx.cluster.message.port` | `7900` | 节点间消息监听端口 |
| `jmqx.cluster.nodeEndpoints` | `node-1=127.0.0.1:7900` | 节点 ID 到消息端点映射 |
| `jmqx.cluster.dispatch.async.enabled` | `true` | 跨节点转发是否经异步执行器（关闭则调用线程同步发送） |
| `jmqx.cluster.dispatch.async.workerCount` | `4` | 异步转发工作线程数 |
| `jmqx.cluster.dispatch.async.queueCapacity` | `100000` | 异步转发队列容量 |
| `jmqx.cluster.dispatch.async.enqueueTimeoutMs` | `2` | 队列满时的入队等待（毫秒），超时即丢弃并计入 `jmqx_cluster_forward_dropped` |

成员与租约：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.cluster.membership.enabled` | `true` | 是否启用成员租约（心跳探测） |
| `jmqx.cluster.membership.heartbeatIntervalMs` | `5000` | 心跳间隔（毫秒） |
| `jmqx.cluster.membership.leaseTtlMs` | `15000` | 租约有效期（毫秒），超时未续约视为成员失联 |

Raft：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.cluster.raft.groupId` | `jmqx-metadata` | Raft 组名 |
| `jmqx.cluster.raft.serverId` | `127.0.0.1:17800` | 当前 Core 的 Raft 地址（必须可达） |
| `jmqx.cluster.raft.initialConf` | `127.0.0.1:17800` | 初始 Core 成员列表 |
| `jmqx.cluster.raft.dataPath` | `data/raft-metadata` | Raft 日志/快照路径 |
| `jmqx.cluster.raft.electionTimeoutMs` | `1000` | 选举超时 |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` | Raft 压缩快照与日志截断周期（秒）。默认每 `1800s` 将分片内存状态机（`CompactedMetadataState`）原子落盘为带 CRC32 校验的 `jmqx-metadata-snapshot.bin` 并截断旧日志；设为 `0` 可关闭周期性快照。相关指标：`jmqx_cluster_raft_snapshot_save_success` / `save_failure` / `load_success` / `entries` |

## 6. 认证（Auth）

通用：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.auth.chain` | 空 | 认证链，逗号分隔，可用类型：`built_in_database` / `http` / `redis` / `mysql` / `postgresql` / `allow_all`。**留空表示不认证、全部放行**（启动日志会有一条 WARNING）。链中出现无法识别的类型时**启动失败**，不会被静默跳过 |
| `jmqx.auth.cacheMillis` | `60000` | 认证结果缓存时间（毫秒）。缓存键为 `clientId + username + password`，更换密码后立即生效 |

HTTP：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.auth.http.url` | `http://127.0.0.1:8080/auth/check` | 鉴权接口 |
| `jmqx.auth.http.timeoutMs` | `2000` | 超时时间（毫秒） |

Redis：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.auth.redis.host` | `127.0.0.1` | Redis 地址 |
| `jmqx.auth.redis.port` | `6379` | Redis 端口 |
| `jmqx.auth.redis.password` | 空 | Redis 密码 |
| `jmqx.auth.redis.db` | `0` | Redis DB |
| `jmqx.auth.redis.keyPrefix` | `jmqx:auth` | 键前缀 |
| `jmqx.auth.redis.timeoutMs` | `2000` | 超时（毫秒） |

MySQL（`jmqx.auth.chain` 包含 `mysql` 时生效）：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.auth.mysql.url` | `jdbc:mysql://127.0.0.1:3306/jmqx` | JDBC 地址 |
| `jmqx.auth.mysql.user` | `root` | 数据库用户名 |
| `jmqx.auth.mysql.password` | 空 | 数据库密码 |
| `jmqx.auth.mysql.query` | `SELECT password FROM mqtt_user WHERE username = ?` | 查询 SQL，第一列为期望的密码 |
| `jmqx.auth.mysql.pool.minIdle` / `maxSize` | 连接池 | HikariCP 连接池参数（另有 `connectionTimeoutMs` / `idleTimeoutMs` / `maxLifetimeMs`） |

PostgreSQL（`jmqx.auth.chain` 包含 `postgresql` 时生效）：键与 MySQL 相同，前缀为 `jmqx.auth.postgresql.*`。

Redis / MySQL / PostgreSQL 中保存的密码按取回值的形状自动识别，逐行迁移即可，无需配置开关；所有比较均为常量时间：

| 存储形式 | 含义 |
|---|---|
| `pbkdf2-sha256$<迭代次数>$<盐>$<hex>` | PBKDF2-HMAC-SHA256（256 位），**推荐**。例如 `pbkdf2-sha256$210000$9f1c3a7b$…` |
| `sha256$<盐>$<hex>`、`sha512$<盐>$<hex>`、`sha1$<盐>$<hex>` | 加盐摘要（摘要输入为 `盐 + 密码`），用于与已有系统共用表 |
| `$2a$…` / `$2b$` / `$2y$…` | bcrypt |
| 其它 | 明文（常量时间比较） |

内置数据库（`jmqx.auth.chain` 包含 `built_in_database` 时生效；用户在控制台「内置数据库用户」页管理，记录存储在代码固定的 `data/auth-built-in-rocksdb`，不可配置）：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.auth.builtInDatabase.accountType` | `username` | 账号字段：`username` 或 `clientid` |
| `jmqx.auth.builtInDatabase.passwordHashAlgorithm` | `sha256` | 新建/导入用户使用的哈希：`plain` / `md5` / `sha` / `sha256` / `sha512` / `bcrypt` / `pbkdf2`。推荐 `pbkdf2`（PBKDF2-HMAC-SHA256，65536 次迭代，加盐）或 `bcrypt`；快速摘要只能防止明文泄露，挡不住离线爆破。校验一律常量时间比较 |
| `jmqx.auth.builtInDatabase.saltPosition` | `suffix` | 盐的位置：`prefix` / `suffix` / `disable`（`pbkdf2` 始终加盐） |

## 7. 鉴权（ACL）

通用：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.acl.chain` | `""` | ACL 链，多个数据源用逗号分隔，可用类型：`file` / `http` / `redis` / `allow_all`。留空表示不鉴权、允许全部；链中出现无法识别的类型时**启动失败** |
| `jmqx.acl.defaultAllow` | `false` | 所有 ACL 数据源都未命中时是否放行（默认拒绝） |
| `jmqx.acl.cacheMillis` | `60000` | 缓存时间（毫秒） |

HTTP：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.acl.http.url` | `http://127.0.0.1:8080/acl/check` | ACL 接口 |
| `jmqx.acl.http.timeoutMs` | `2000` | 超时（毫秒） |

Redis：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.acl.redis.host` | `127.0.0.1` | Redis 地址 |
| `jmqx.acl.redis.port` | `6379` | Redis 端口 |
| `jmqx.acl.redis.password` | 空 | Redis 密码 |
| `jmqx.acl.redis.db` | `0` | Redis DB |
| `jmqx.acl.redis.keyPrefix` | `jmqx:acl` | 键前缀 |
| `jmqx.acl.redis.timeoutMs` | `2000` | 超时（毫秒） |

File：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.acl.file.path` | `acl-rules.txt` | ACL 规则文件 |

## 8. 消息桥接（Bridge）

通用：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.bridge.enabled` | `false` | 是否启用桥接 |
| `jmqx.bridge.types` | `kafka,rocketmq,mysql` | 目标类型列表 |
| `jmqx.bridge.async.enabled` | `true` | 是否异步（兼容旧键：`jmqx.bridge.async`） |
| `jmqx.bridge.async.queueCapacity` | `10000` | 异步队列容量 |
| `jmqx.bridge.async.workerCount` | `1` | 异步 worker 数 |

Kafka：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.bridge.kafka.bootstrapServers` | `127.0.0.1:9092` | Kafka 地址 |
| `jmqx.bridge.kafka.topic` | `jmqx-messages` | 目标 topic |
| `jmqx.bridge.kafka.acks` | `1` | acks 策略 |
| `jmqx.bridge.kafka.clientId` | `jmqx-bridge` | clientId |
| `jmqx.bridge.kafka.compressionType` | `none` | 压缩类型 |

RocketMQ：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.bridge.rocketmq.nameServer` | `127.0.0.1:9876` | NameServer 地址 |
| `jmqx.bridge.rocketmq.producerGroup` | `jmqx-bridge-group` | 生产者组 |
| `jmqx.bridge.rocketmq.topic` | `JMQX_MESSAGES` | 目标 topic |
| `jmqx.bridge.rocketmq.syncSend` | `false` | 同步发送 |
| `jmqx.bridge.rocketmq.timeoutMs` | `3000` | 超时（毫秒） |

MySQL：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.bridge.mysql.driver` | 空 | JDBC 驱动类 |
| `jmqx.bridge.mysql.url` | `jdbc:mysql://127.0.0.1:3306/jmqx` | JDBC 地址 |
| `jmqx.bridge.mysql.user` | `root` | 用户名 |
| `jmqx.bridge.mysql.password` | 空 | 密码 |
| `jmqx.bridge.mysql.table` | `jmqx_bridge_message` | 表名 |
| `jmqx.bridge.mysql.autoCreateTable` | `true` | 启动自动建表 |
| `jmqx.bridge.mysql.pool.minIdle` / `maxSize` | `1` / `8` | HikariCP 连接池大小 |
| `jmqx.bridge.mysql.pool.connectionTimeoutMs` | `3000` | 获取连接超时（毫秒） |
| `jmqx.bridge.mysql.pool.idleTimeoutMs` | `60000` | 空闲连接回收时间（毫秒） |
| `jmqx.bridge.mysql.pool.maxLifetimeMs` | `600000` | 连接最长存活时间（毫秒） |

## 9. 管理控制台（Admin Panel）

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.admin.panel.enabled` | `true` | 是否启动内嵌控制台与 REST API |
| `jmqx.admin.panel.host` | `127.0.0.1` | 监听地址。**默认只绑回环**：管理端口默认无 TLS，首次启动的口令是随机生成的（见下方说明）。Docker 镜像与 Kubernetes 清单显式设为 `0.0.0.0`，自行暴露到其他网卡前请先改口令并开启下方 `tls.enabled` |
| `jmqx.admin.panel.port` | `18081` | 监听端口 |
| `jmqx.admin.panel.basePath` | `/admin` | 页面路径前缀 |
| `jmqx.admin.panel.tls.enabled` | `false` | 控制台端口改用 HTTPS（PEM 证书链 + 私钥，同 `jmqx.broker.tls.*` 的文件格式；私钥口令用 `tls.privateKeyPassword`） |
| `jmqx.admin.panel.tls.certChainFile` | 空 | PEM 证书链文件 |
| `jmqx.admin.panel.tls.privateKeyFile` | 空 | PEM 私钥文件（PKCS#8） |
| `jmqx.admin.panel.tls.privateKeyPassword` | 空 | 私钥口令（加密私钥时填写） |
| `jmqx.admin.panel.session.idleTimeoutSeconds` | `1800` | 登录会话 token 的空闲过期时间（秒），每次请求顺延 |
| `jmqx.admin.panel.session.absoluteTimeoutSeconds` | `43200` | 登录会话 token 的最长有效期（秒），到点必须重新登录 |
| `jmqx.admin.panel.session.maxSessions` | `100` | 同时有效的会话 token 数上限，超出时淘汰最先过期的一个 |
| `jmqx.admin.panel.login.maxFailures` | `5` | 同一来源地址在窗口内允许的登录失败次数（Basic 认证失败同样计入），达到后锁定 |
| `jmqx.admin.panel.login.windowSeconds` | `60` | 失败次数统计窗口（秒） |
| `jmqx.admin.panel.login.baseLockSeconds` | `30` | 首次锁定时长（秒），之后每再失败一次翻倍，直到 `maxLockSeconds`；锁定期间返回 HTTP 429 并带 `Retry-After` |
| `jmqx.admin.panel.login.maxLockSeconds` | `600` | 锁定时长上限（秒）。锁定按**来源地址**计，不会被第三方用错误口令把真正的管理员锁死 |
| `jmqx.admin.panel.internalToken` | 空 | 节点间上报接口 `/api/v1/internal/*` 的共享密钥（请求头 `X-Jmqx-Internal-Token`）。留空表示不接受 token，只能用管理员凭据访问 |
| `jmqx.admin.panel.maxRequestBodyBytes` | `1048576` | 请求体大小上限，超出返回 HTTP 413 |
| `jmqx.admin.panel.persistence.enabled` | `true` | 是否把控制台配置/审计持久化到 RocksDB |
| `jmqx.admin.panel.persistence.rocksdb.path` | `data/admin-state-rocksdb` | 持久化目录 |

> 管理员口令通过 `jmqx.admin.auth.username` / `jmqx.admin.auth.password` 配置，首次启动后会被固化到上述 RocksDB 中，之后**以持久化值为准**，再改 YAML 不会生效（需在控制台"修改密码"中修改）。

> **控制台登录方式**：页面登录调用 `POST /api/v1/admin/login` 用用户名/口令换取一个随机会话 token（仅存于内存，浏览器放在 sessionStorage），之后以 `Authorization: Bearer <token>` 访问；`POST /api/v1/admin/logout` 注销；修改口令会让**所有**会话 token 失效。脚本与节点上报仍可直接使用 HTTP Basic。所有非 GET 的 API 请求必须是 JSON 请求体且同源（校验 `Origin` / `Sec-Fetch-Site` / `Content-Type`），跨站表单提交返回 403。

## 10. 存储与持久化

统一 RocksDB 引擎（9 个 Column Family 共享 block cache 与 write buffer）：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.storage.rocksdb.path` | `data/jmqx-rocksdb` | 统一 RocksDB 目录 |
| `jmqx.storage.durability` | `balanced` | 持久化模式：`strict`（每次写入 fsync）/ `balanced`（WAL，不 fsync）/ `memory_first`（QoS/遗嘱状态先在内存，异步落盘） |
| `jmqx.storage.async.enabled` | `true` | 写入是否经异步执行器（按 key 分条，保证同一 key 的写入顺序） |
| `jmqx.storage.async.workerCount` | `2` | 异步写入线程数 |
| `jmqx.storage.async.queueCapacity` | `20000` | 异步写入队列容量 |
| `jmqx.storage.async.enqueueTimeoutMs` | `2` | 队列满时的入队等待（毫秒），超时退回同步写入 |
| `jmqx.qos1.inflight.rocksdb.path` | `data/qos1-inflight-rocksdb` | 兼容旧版的独立路径，提供统一引擎时不再使用（QoS1 在 `cf_qos1`） |
| `jmqx.qos2.inflight.rocksdb.path` | `data/qos2-inflight-rocksdb` | 同上（QoS2 在 `cf_qos2`） |
| `jmqx.will.persist.enabled` | `true` | 遗嘱消息是否持久化（`cf_will`） |
| `jmqx.will.persist.rocksdb.path` | `data/will-rocksdb` | 兼容旧版的独立路径 |

RocksDB 写失败会累计到指标 `jmqx_storage_rocksdb_write_failures`，首次及之后每 100 次打一条 SEVERE 日志。

## 11. 节点上报（Admin Sync）

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jmqx.admin.enabled` | `false` | 是否把本节点的指标/面板数据上报到集中管理端（集群统一概览时各节点都开启并指向同一 `url`） |
| `jmqx.admin.url` | `http://127.0.0.1:18081` | 管理端地址 |
| `jmqx.admin.clusterId` | `default` | 上报所属集群 |
| `jmqx.admin.nodeIp` | 空 | 上报使用的节点 IP，空则自动探测 |
| `jmqx.admin.http.connectTimeoutMs` | `1500` | 上报 HTTP 连接超时 |
| `jmqx.admin.http.requestTimeoutMs` | `3000` | 上报 HTTP 请求超时 |
| `jmqx.admin.metrics.intervalMs` | `5000` | 指标上报周期 |
| `jmqx.admin.dashboard.publishIntervalMs` | `2000` | 面板数据发布周期 |

## 12. 推荐做法

1. 配置管理统一使用环境隔离文件，不要直接改默认模板。
2. 生产环境固定 Core 配置，变更采用灰度。
3. 对 `cacheMillis`、`timeoutMs`、`queueCapacity` 类参数建立基线。
4. 重大变更前执行 [集群故障演练手册](05-cluster-failure-drill.md)。
