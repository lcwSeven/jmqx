# JMQX 架构设计方案

> **目标定位**：打造基于 **Java 25 LTS + Netty 4.2 原生传输（io_uring / Epoll / KQueue）** 的高性能分布式 MQTT Broker，在**单机百万级连接、低延迟、高吞吐扇出、MQTT 3.1.1 / 5.0 完整协议栈、SQL 规则引擎与数据集成、Core/Replicant 水平扩展**上提供生产级体验，同时保留 Java 生态可观测、易二次开发的工程优势。

---

## 1. 目标指标与现状架构瓶颈诊断

### 1.1 量化性能与能力目标

| 维度 | 早期原型基线 | 目标能力 | 核心支撑技术 |
|---|---|---|---|
| **Java 基线** | JDK 17 | **JDK 25 LTS** | Generational ZGC、紧凑对象头（JEP 519）、无 Pinning 虚拟线程（JEP 491） |
| **单机长连接容量** | 设计目标 300k（NIO） | **500k ~ 1M+ / 节点**（8C16G ~ 16C32G） | `io_uring`/Epoll、紧凑对象头、懒初始化连接态、共享 EventLoopGroup |
| **单机消息吞吐（QoS0）** | 堆拷贝 + 逐订阅编码 | **300k ~ 800k msg/s**（扇出更高） | Direct `ByteBuf` 零拷贝、扇出预编码共享帧、Exact-Match O(1) 路由 |
| **单机消息吞吐（QoS1）** | 多次 `.clone()` + 冗余 RocksDB 删写 | **100k ~ 250k msg/s** | 单 RocksDB 多 CF、批量 Group-Commit `WriteBatch`、`HashedWheelTimer` |
| **P99 投递延迟** | 受 GC / 锁 / 线程切换波动 | **< 2 ms**（常规）/ **< 5 ms**（高负载） | Generational ZGC（<0.5ms 停顿）、EventLoop 零切换快路径 |
| **集群规模** | 单 Raft 组 + 单在途 RPC | **千万级连接**（3~5 Core + N Replicant） | Multi-Raft 分片、全双工多路复用 RPC、动态服务发现与自动扩缩容 |
| **MQTT 协议完备度** | 3.1.1 核心 + 5.0 基础 | **MQTT 3.1.1 / 5.0 全特性对齐** | 离线 `MQueue`、Topic Alias、`Receive Maximum` 流控、Expiry、User Properties |
| **数据集成与规则引擎** | 简单主题过滤 Bridge | **SQL 规则引擎 + 统一连接器池 + 死信/指标** | 编译期无反射 AST、独立有界批量 Sink、连接池复用 |
| **运维与企业级能力** | 内嵌简易 Admin | **Prometheus + OTel + 优雅排水 + RBAC/审计** | Micrometer、在线动态配置、K8s 无损滚动升级 |

### 1.2 早期架构瓶颈复盘（基于代码实测）

1. **传输与内存拷贝瓶颈**：`NettyMqttEndpointServer` 使用 Netty 4.2 已废弃的 `NioEventLoopGroup`，且 MQTT / MQTTS / WS / WSS **四端口各自独立创建线程池**；每条 `PUBLISH` 在 `preparePublish` 中立即将 Direct `ByteBuf` 拷贝为堆 `byte[]`，QoS1/2 再 `.clone()` 多次，高扇出时重复编码 N 次。
2. **核心单体过重与数据结构放大**：`MqttBrokerMessageHandler`（2300+ 行）耦合十余种职责；`TopicTrieNode` 每个节点默认创建 **5 个 `ConcurrentHashMap`**，海量唯一设备主题下堆内存急剧膨胀；每次路由使用正则 `String.split("/", -1)`；`SharedSubscriptionManager` 虽使用 `CopyOnWriteArrayList`，热路径仍加 `synchronized` 并全量拷贝 `ArrayList`。
3. **会话与 MQTT 5.0 协议断层**：`LocalSessionRegistry` 断连即删除会话，缺少真正的离线会话消息队列（`MQueue`）、按连接 `Receive Maximum` 流控窗口、单连接动态 KeepAlive（`1.5 × keepAlive`）、`Topic Alias`、遗嘱延迟（Will Delay）、消息 TTL、`User Properties` 透传。
4. **存储碎片与连接器隐患**：单节点打开 **5+ 个独立 RocksDB 实例**（内存缓存与写缓冲各自为政）；`BuiltInDatabaseAuthProvider` 在**每次认证时 `RocksDB.openReadOnly` 打开再关闭**；`RocksDbRetainedMessageStore` 通配符订阅触发全表扫描（`seekToFirst()`）；`RedisAuthProvider` / `RedisAclAuthorizer` 每次请求新建 TCP Socket；Auth/ACL 缓存无 `maxSize` 上限。
5. **集群元数据吞吐天花板**：全局共用 **1 个 SOFAJRaft 组**承载所有订阅/上下线/Retained/管理配置；`NettyMetadataCommandGateway` 用 `synchronized` + 单 `CountDownLatch`，每个 Replicant 到 Core 仅支持 **1 个在途请求**（1ms RTT 下封顶 1,000 ops/s）；`DefaultGlobalSubscriptionRegistry` 路由时遍历全部共享组；跨节点转发依赖静态 `nodeEndpoints` 且每次序列化走 `ByteArrayOutputStream`。

---

## 2. Java 25 LTS 升级战略与依赖清理

### 2.1 为何直上 Java 25 LTS

| JDK 25 特性 | 引入版本 | 对 JMQX 的实质价值 |
|---|---|---|
| **Generational ZGC**（默认分代 ZGC） | JDK 23+ / **25 LTS** | 16G~64G 堆下 GC 停顿稳定在 **< 0.5ms**，消除大连接下 GC 停顿引发的 KeepAlive 集体断连风暴 |
| **Virtual Threads 无 `synchronized` Pinning**（JEP 491） | JDK 24 / **25 LTS** | 解除 JDBC / HikariCP / OkHttp / RocksDB 中 `synchronized` 对载体线程的钉死，所有外部 Auth/ACL/Bridge/Rule I/O 统一走带信号量限流的虚拟线程 |
| **Compact Object Headers**（JEP 519） | **25 LTS** | 对象头压缩至 **8 字节**，百万连接 × 每连接 ~15 个核心对象，直接节省 **10%~20% 堆内存**并提升 CPU Cache 命中率 |
| **Scoped Values**（JEP 506） | **25 LTS** | 替代 `ThreadLocal` 在虚拟线程/异步链路中零开销透传 `tenantId` / `clientId` / `traceId` |
| **FFM API（JEP 454）+ Netty 4.2 原生 `IoUring`** | JDK 22+ / Netty 4.2 | 配合 Linux `io_uring` 大幅降低系统调用开销，单机突破百万连接与极限小包吞吐 |
| **AOT 类加载与方法预热（Project Leyden）** | JDK 24 / **25 LTS** | 容器冷启动时间缩减 50%+，K8s 弹性扩容 Replicant 秒级进入峰值性能 |

### 2.2 标准 JVM 运行参数模板

```text
-XX:+UseZGC
-XX:+UseCompactObjectHeaders
--add-opens=java.base/java.util=ALL-UNNAMED
--add-opens=java.base/java.lang=ALL-UNNAMED
```

### 2.3 构建与依赖基线清理
- `maven.compiler.release` = `25`，Docker 镜像升级为 `maven:3.9-eclipse-temurin-25`（构建）+ `eclipse-temurin:25-jre`（运行）。
- **移除父 POM 中未使用的 `spring-boot-dependencies` BOM**，显式声明 `org.yaml:snakeyaml:2.2`。
- 升级构建插件：`maven-compiler-plugin` `3.14.0`、`maven-surefire-plugin` `3.5.2`、`maven-shade-plugin` 支持 Java 25 class file major version 69。
- 引入 Netty 4.2 原生传输类库与多平台运行时依赖：`io_uring`（`linux-x86_64` / `linux-aarch_64`）、`epoll`（`linux-x86_64` / `linux-aarch_64`）、`kqueue`（`osx-x86_64` / `osx-aarch_64`）。
- 全面迁移废弃的 `NioEventLoopGroup` 至 Netty 4.2 `MultiThreadIoEventLoopGroup` + `IoHandlerFactory`。

---

## 3. 目标架构（10 模块分层设计）

```mermaid
flowchart TD
    subgraph ClientLayer["客户端接入层 (MQTT / MQTTS / WS / WSS / QUIC预留)"]
        C1["IoT 设备 / 移动端 / 网关"]
    end

    subgraph Transport["jmqx-transport (共享原生 EventLoopGroup)"]
        T1["IoUring / Epoll / KQueue / NIO 统一接入"]
        T2["TLS / WebSocket / 动态 KeepAlive / 写水位线背压"]
        T3["零拷贝 ByteBuf 编解码与 QoS0 扇出预编码"]
    end

    subgraph Protocol["jmqx-protocol (MQTT 3.1.1 & 5.0 完整协议模型)"]
        P1["协议校验 / TopicAlias / Properties / ReasonCode"]
        P2["SPI 边界: Hook / Auth / ACL / Rule / Storage"]
    end

    subgraph CoreEngine["核心引擎层"]
        S1["jmqx-session\n在线/离线会话 Actor + MQueue + FlowControl + WheelTimer"]
        R1["jmqx-router\nTier1 精确匹配表 + Tier2 紧凑通配符 Trie + 无锁共享订阅"]
        B1["jmqx-broker\nConnect / Sub / Publish / QoS / Disconnect 分治处理器"]
    end

    subgraph AsyncExt["扩展与数据集成层 (JDK 25 虚拟线程隔离)"]
        E1["jmqx-security\nAuth/ACL 快路径 + 有界 Caffeine 缓存 + 连接池"]
        E2["jmqx-rule\nSQL 规则引擎 + 批量 Sink (Kafka/RocketMQ/DB/HTTP)"]
    end

    subgraph Storage["jmqx-storage (统一存储引擎)"]
        ST1["单 RocksDB 实例 9 个 ColumnFamily\n(Retained/Session/MQueue/QoS1/QoS2In/QoS2Out/Will/Admin/Auth)"]
        ST2["Retained 前缀索引 + Group-Commit 分层耐久"]
    end

    subgraph Cluster["jmqx-cluster (Core/Replicant 2.0)"]
        CL1["ConsensusEngine SPI + SOFAJRaft Multi-Raft 分片\n(raft-control / raft-route-N / raft-session-N)"]
        CL2["全双工多路复用元数据 RPC + 批量共识提交 + RLOG 同步"]
        CL3["零拷贝条带化跨节点数据转发 + 动态成员发现"]
    end

    subgraph ControlPlane["控制面与可观测"]
        OB1["jmqx-observability\nMicrometer + Prometheus + OTel + Async Logging"]
        AD1["jmqx-admin & jmqx-app\nREST API v2 + 控制台 + 优雅排水 + 分层装配"]
    end

    C1 --> Transport
    Transport --> Protocol
    Protocol --> B1
    B1 --> S1
    B1 --> R1
    B1 --> E1
    B1 --> E2
    S1 --> Storage
    R1 --> Storage
    B1 --> Cluster
    Cluster --> Storage
    ControlPlane -. "监控 / 治理 / 编排" .-> CoreEngine
    ControlPlane -.-> Cluster
```

> 图中 `jmqx-session` / `jmqx-router` / `jmqx-broker` / `jmqx-security` / `jmqx-storage` / `jmqx-observability` / `jmqx-admin` 是**逻辑子系统**，不是 Maven 模块：它们分别位于 `jmqx-core`（session、router、broker、storage 包）、`jmqx-plugin`（security：Auth/ACL 提供方）和 `jmqx-app`（observability、admin）中。实际的 Maven 模块共 9 个：`common` / `protocol` / `rule` / `plugin` / `cluster` / `core` / `transport` / `bench` / `app`。

---

## 4. 六大核心子系统深度设计

### 4.1 传输层与零拷贝扇出（`jmqx-transport`）

1. **统一原生传输工厂（`NettyTransportSupport`）**
   - 四个协议端点（MQTT / MQTTS / WS / WSS）**共享同一组 Boss / Worker `MultiThreadIoEventLoopGroup`**，线程数精准绑定 CPU 核数。
   - 自动按优先级选择：`IoUring`（Linux 5.10+）→ `Epoll`（Linux）→ `KQueue`（macOS）→ `NIO`（兜底），支持通过 `-Djmqx.transport.type=auto|io_uring|epoll|kqueue|nio` 显式覆盖。
   - 生产级 Socket 参数模板：`SO_BACKLOG=65535`、`SO_REUSEADDR=true`、`TCP_NODELAY=true`、`SO_KEEPALIVE=true`、`ALLOCATOR=PooledByteBufAllocator.DEFAULT`、`WRITE_BUFFER_WATER_MARK(32KB, 64KB)`。
2. **每连接动态 KeepAlive**
   - 握手前使用短 `IdleStateHandler`（如 15s）防空连接占坑；`CONNACK` 成功后按客户端声明的 `keepAlive` 动态替换为 `ceil(keepAlive * 1.5)` 秒（`keepAlive=0` 则移除）。
3. **零拷贝 Direct `ByteBuf` 路由与 QoS0 预编码广播**
   - 入站 `MqttPublishMessage` 封装为引用计数的 `RoutableMessage`（持有 `payload.retainedSlice()`），仅持久化/桥接等冷路径按需转 `byte[]`。
   - 单条 QoS0 消息命中多个本地订阅者时，**预编码一次完整 MQTT PUBLISH 线缆帧 `ByteBuf`**，向每个订阅者写入 `encodedFrame.retainedDuplicate()`，将扇出编码 CPU 与堆分配降低 80%+。

### 4.2 双层极速路由引擎（`jmqx-router`）

- **Tier 1 精确匹配表**：不含 `+`/`#` 的订阅放入 `ConcurrentHashMap<String, ExactBucket>`，覆盖 90%+ IoT 精确主题，O(1) 无锁命中、零分词。
- **Tier 2 紧凑通配符 Trie**：仅含 `+`/`#` 的 filter 入 Trie；维护 `AtomicInteger wildcardFilterCount`，为 0 时直接跳过。节点内部集合**懒初始化**（非空时才分配），单节点内存占用下降 75%+；手写 `indexOf('/')` 游标遍历，消除 `String.split("/", -1)` 正则与数组分配。
- **无锁共享订阅**：`SharedSubscriptionManager` 改用不可变快照数组 `volatile String[] members`（写时加锁拷贝替换），读路径零锁零拷贝，配合 `AtomicInteger` 轮询和 `channel.isWritable()` 慢消费者熔断剔除。

### 4.3 会话引擎、流控与 MQTT 5.0 完整对齐（`jmqx-session` + `jmqx-protocol`）

- **一等公民 `SessionState`**：支持在线态（绑定 Channel）和离线持久化态（保留订阅、未确认 Inflight 与有界离线队列 `MQueue`）。
- **有界 `MQueue` 与溢出策略**：可配置长度上限与溢出策略（`drop_oldest` / `drop_newest` / `force_disconnect`），支持溢出落盘 `cf_mqueue`。
- **`Receive Maximum` 流控窗口**：双向飞行窗口控制，超窗消息进入 `MQueue` 排队，`PUBACK`/`PUBCOMP` 后按水位补发。
- **单实例 `HashedWheelTimer`**：统一驱动 Session Expiry、Will Delay、Message Expiry 和 QoS1/2 重传，替代无界 `DelayQueue`。
- **MQTT 5.0 完整特性对齐清单**：Topic Alias（入站解码 + 出站压缩）、按订阅粒度 `No Local` / `Retain As Published` / `Retain Handling 0/1/2`、Subscription Identifiers、User Properties / Payload Format Indicator / Content Type / Response Topic / Correlation Data 全链路透传、Server-Assigned ClientId、完整 Reason Code 体系、Maximum Packet Size / Server Keep Alive / Shared Subscription Available。

### 4.4 统一存储引擎（`jmqx-storage`）

- **单 RocksDB 实例 + 9 个 Column Family**：`cf_retained`、`cf_session`、`cf_mqueue`、`cf_qos1`、`cf_qos2_in`、`cf_qos2_out`、`cf_will`、`cf_admin`、`cf_builtin_auth`，共享统一堆外 `LRUCache` 和 `WriteBufferManager`。
- **修复 `BuiltInDatabaseAuthProvider`**：直接复用 `cf_builtin_auth` 常驻句柄 + 热缓存，彻底消除每次登录 `RocksDB.openReadOnly` 打开关闭的致命开销。
- **Retained 前缀索引**：维护轻量 `RetainedTopicIndex`（仅存 topic key）或利用 RocksDB prefix seek，消除通配符订阅全表扫描，并支持 `Message Expiry Interval` 惰性过期。
- **QoS 耐久三档策略**：
  - `strict`：WAL 同步刷盘；
  - `balanced`（默认）：后台微批合并为单次 RocksDB `WriteBatch`（Group-Commit）；
  - `memory_first`：纯内存飞行态（极限压测场景）。
  - 消除写 QoS1 顺手删 QoS2 的冗余磁盘操作。

### 4.5 集群架构 2.0：ConsensusEngine SPI + Multi-Raft（`jmqx-cluster`）

- **抽象 `ConsensusEngine` SPI**：隔离共识层契约，首期基于现有 **SOFAJRaft** 演进为 Multi-Raft，便于后续按需替换实现。
- **Multi-Raft 领域与哈希分片**：
  - `raft-control`（1 组）：管理配置、成员租约表、黑名单、内置用户、规则定义。
  - `raft-route-[0..K-1]`（默认 4~8 组，按 `topicFilter` 哈希）：订阅路由与 Retained 元数据。
  - `raft-session-[0..K-1]`（默认 4~8 组，按 `clientId` 哈希）：会话上线、踢人与跨节点接管。
  - **微批共识提交**：`AsyncMetadataCommandSubmitter` 将 1~2ms 窗口内落入同一分片的命令打包为 `BatchMetadataCommand` 走一次 Raft 提交。
- **全双工多路复用元数据 RPC**：重写 `NettyMetadataCommandGateway`，移除 `synchronized` + 单 `CountDownLatch`，改为 `ConcurrentHashMap<Long, CompletableFuture<SubmitResponse>>` 按 `requestId` 关联，单连接支持千级并发在途请求与自动 Leader 重定向。
- **动态集群成员发现**：节点向 `raft-control` 注册心跳租约（`nodeId -> role / messageAddr / rpcAddr / draining`），支持种子节点或 K8s Headless Service DNS 自动组网，取消静态 `nodeEndpoints`。
- **零拷贝条带化数据面**：`NettyClusterMessageTransport` 直接编解码 Pooled `ByteBuf`，对每个 Peer 支持多连接条带化（按 topic 哈希保序）+ 微批 Flush。
- **全局路由表升级**：`DefaultGlobalSubscriptionRegistry` 升级为 Exact Hash + 共享组感知单 Trie，消除对全部共享组的 O(G) 遍历。

### 4.6 安全、SQL 规则引擎与可观测性（`jmqx-security` / `jmqx-rule` / `jmqx-observability` / `jmqx-admin`）

- **安全管线**：保留 `tryAuthenticateFast` / `tryAuthorizeFast` 零切换快路径；慢路径统一交由 **JDK 25 虚拟线程 + Bulkhead 信号量**执行；引入 **Caffeine** 有界 W-TinyLFU 缓存替代无界 `ConcurrentHashMap`；引入 **Lettuce** 连接池替换 Redis Auth/ACL 每次新建 TCP Socket。
- **SQL 规则引擎（`jmqx-rule`）**：
  - 规则语法：`SELECT ... FROM "t/#" WHERE ...` 编译为轻量无反射 AST 执行树（支持 JSON payload 提取、metadata 字段过滤与函数转换）。
  - 多 Sink 并行执行：Republish、Kafka 异步批量、RocketMQ、JDBC 批量 `executeBatch`、Webhook。每个 Sink 独立有界异步队列、攒批参数（`maxBatchSize` / `maxLingerMs`）、退避重试与死信指标，慢下游绝不反压 Broker 主链路。
- **可观测与运维**：Micrometer + Prometheus `/metrics`、OpenTelemetry Trace、Logback `AsyncAppender`（`neverBlock=true`）、优雅排水（`draining` 状态平滑迁移连接）、按领域拆分 `AdminPanelServer` 与 `JmqxApplication`。

---

## 5. 已确认架构决策记录（ADR）

| 编号 | 决策项 | 结论 |
|---|---|---|
| ADR-01 | Java 目标版本 | 直接升级 **Java 25 LTS**（启用 Generational ZGC、Compact Object Headers、无 Pinning 虚拟线程） |
| ADR-02 | 配置与 Admin API 兼容性 | 按统一规范做破坏性清理与重构，同步更新文档与控制台前端 |
| ADR-03 | 规则引擎与数据集成深度 | 构建完整 SQL 规则引擎（`SELECT/WHERE` + 多批量隔离 Sink） |
| ADR-04 | 集群共识层演进策略 | 抽象 `ConsensusEngine` SPI，首期基于现有 SOFAJRaft 演进为 Multi-Raft |

---

## 6. 分阶段实施路线图与验收门禁

| 阶段 | 核心交付物 | 验收门禁（DoD） |
|---|---|---|
| **Phase 0：JDK 25 升级与原生传输基座**（已完成） | 升级 POM/Docker/脚本至 JDK 25 LTS；移除无关 Spring Boot BOM；接入 Netty 4.2 原生传输工厂与共享 EventLoopGroup；配置 ZGC + Compact Object Headers；固化本设计文档 | JDK 25 下全 9 模块 `clean test` 与 Fat JAR `package` 100% 通过；JVM 接受 `-XX:+UseZGC -XX:+UseCompactObjectHeaders` |
| **Phase 1：传输零拷贝与核心引擎重构**（已完成） | 零拷贝 `ByteBuf` 路由与 QoS0 预编码扇出；拆解 `MqttBrokerMessageHandler` 为分治处理器；双层路由（Exact O(1) + 懒初始化无正则 Trie）；无锁 `SharedSubscriptionManager`；异步 Logback | 相同硬件下单机 QoS0 吞吐提升 **3x~5x**，百万主题 Trie 堆占用下降 **60%+** |
| **Phase 2：统一存储 + 会话 Actor + MQTT 5.0**（已完成） | 单 RocksDB 9 CF 引擎 + 修复 `BuiltInDatabaseAuthProvider`；Retained 前缀索引；`HashedWheelTimer`；离线 `MQueue` + `Receive Maximum` 流控 + 动态 KeepAlive；MQTT 5.0 核心特性全量对齐 | 通过 MQTT 3.1.1 & 5.0 一致性测试集；QoS1/2 崩溃恢复通过；QoS1 吞吐提升 **2x~4x** |
| **Phase 3：集群 2.0（Multi-Raft + 多路复用）**（已完成） | `ConsensusEngine` SPI + Multi-Raft 分片与批量提交；全双工多路复用 `NettyMetadataCommandGateway`；零拷贝条带化 `NettyClusterMessageTransport`；动态成员发现；全局路由升级 | 3 Core + 2 Replicant 集群元数据写吞吐提升 **10x+**；Leader 切换与宕机恢复自动化演练通过 |
| **Phase 4：虚拟线程安全管线 + SQL 规则引擎**（已完成） | 虚拟线程 + Bulkhead 安全执行器；Caffeine 有界缓存；Lettuce Redis 连接池；`jmqx-rule` SQL 规则引擎与多批量隔离 Sink | 外部慢 Auth/ACL/Sink 注入 500ms 延迟时 Broker 主链路 P99 不抖动；规则引擎集成测试通过 |
| **Phase 5：可观测、控制面与百万级压测**（已完成） | Micrometer + Prometheus `/metrics`；`/healthz` & `/readyz`；模块化 REST API v2（`AdminApiV2Router`）；`GracefulDrainController` 优雅排水；`jmqx-bench` 升级 Netty 4.2 + ZGC 实跑验证 | JDK 25 全 10 模块测试通过，ZGC + Compact Object Headers Fat JAR 实跑探针与指标验收通过 |
