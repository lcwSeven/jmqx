# JMQX v2

JMQX 是一个基于 **Java 25 LTS + Netty 4.2 原生传输（`io_uring` / Epoll / KQueue / NIO）** 的高性能分布式 MQTT 3.1.1 & 5.0 Broker，面向百万级连接、亚毫秒级 P99 延迟、高吞吐扇出、EMQX 风格 SQL 规则引擎与水平扩展，目标是对标并可替代 EMQX 5.x。

- 官方网站（GitHub Pages）：https://lcwseven.github.io/jmqx/ （源码位于 [website/](website/)，由 [pages.yml](.github/workflows/pages.yml) 自动部署）

## 文档导航

- 架构设计与演进路线：[JMQX v2 架构重设计方案（对标 EMQX）](docs/10-v2-architecture-design.md)
- 快速开始：见“快速开始”章节
- 架构与集群：见“架构总览”与“集群部署”
- 可观测与 API v2：见“可观测性、优雅排水与 REST API v2”
- 配置参考：见“核心配置”
- 常见问题：见“FAQ”
- 分册文档：
  - [概念与架构](docs/01-concepts-and-architecture.md)
  - [部署与运维](docs/02-deployment-and-operations.md)
  - [最佳实践](docs/03-best-practices.md)
  - [配置项完整参考](docs/04-configuration-reference.md)
  - [集群故障演练手册](docs/05-cluster-failure-drill.md)
  - [管理页面（Admin Console）](docs/06-admin-console.md)
  - [JMQX 功能与使用指南](docs/08-jmqx-overview-and-usage.md)
  - [JMQX 性能优化路线图](docs/09-performance-roadmap.md)

## 版本兼容矩阵

| 组件 | 版本 | 说明 |
|---|---|---|
| JDK | **25 LTS** | 启用 Generational ZGC、Compact Object Headers、无 Pinning 虚拟线程 |
| Maven | 3.9+ | 多模块构建与启动 |
| Netty | `4.2.5.Final` | 原生 `io_uring` / Epoll / KQueue / NIO 传输与零拷贝 `ByteBuf` |
| SOFAJRaft | `1.4.0` | `ConsensusEngine` SPI + Multi-Raft 分片共识 |
| RocksDB JNI | `9.2.1` | 统一单实例 9 列族持久化引擎（已排除冲突的 `rocketmq-rocksdb`） |
| Caffeine | `3.2.0` | Auth / ACL 有界 W-TinyLFU 缓存 |
| Lettuce | `6.5.5.RELEASE` | 多路复用长连接 Redis 客户端 |
| Micrometer / Prometheus | `1.14.5` | `/metrics` 指标暴露（JVM/ZGC/连接/存储/安全/规则） |

## 架构总览

### 核心特性（v2）

- **传输与零拷贝扇出**：MQTT / MQTTS / WS / WSS 四端口共享同一组原生 `MultiThreadIoEventLoopGroup`（按 `io_uring -> epoll -> kqueue -> nio` 自动探测）；支持 Direct `ByteBuf` 引用计数路由与 QoS 0 预编码帧广播扇出；异步非阻塞 Logback。
- **双层路由与无锁共享订阅**：Tier 1 精确主题 O(1) 哈希表（单订阅者不分配 `Set`）+ Tier 2 懒初始化无正则通配符 Trie；`SharedSubscriptionManager` 采用不可变快照数组实现读路径零锁零拷贝。
- **统一存储与会话引擎**：单 RocksDB 实例 9 列族（`default`、`cf_retained`、`cf_qos1`、`cf_qos2`、`cf_will`、`cf_mqueue`、`cf_session`、`cf_admin`、`cf_builtin_auth`），共享 64 MB `LRUCache` / 64 MB `WriteBufferManager` / Bloom Filter / LZ4；`RetainedTopicIndex` 前缀索引消除全表扫描并支持 TTL；持久化离线 `MQueue`（`cf_mqueue`）与持久化会话订阅快照（`cf_session`，保留完整 MQTT 5.0 `SubscriptionOptions`）在重启后自动恢复；`BuiltInDatabaseAuthProvider` 常驻句柄与快路径哈希；`HashedWheelTimer` 驱动重传、会话过期与延迟遗嘱。
- **MQTT 3.1.1 & 5.0 核心对齐**：Server-Assigned ClientId、动态 KeepAlive（`ceil(keepAlive * 1.5)`）、`Topic Alias`、订阅选项（`No Local`、`Retain As Published`、`Retain Handling 0/1/2`、`Subscription Identifier`）、属性透传（`User Properties`、`Payload Format Indicator`、`Content Type`、`Response Topic`、`Correlation Data`、`PUBLICATION_EXPIRY_INTERVAL`）、有界离线 `MQueue`、`Receive Maximum` 流控、`Maximum Packet Size`、`Will Delay Interval`、`DISCONNECT(0x04)`。
- **Cluster 2.0**：`ConsensusEngine` SPI + SOFAJRaft Multi-Raft（`control` / `route-0..K-1` / `session-0..K-1`）+ 微批提交（`submitBatch`）；全双工多路复用元数据 RPC + 虚拟线程处理提交；零拷贝 Direct `ByteBuf` TLV 条带化集群数据面；动态成员租约心跳与 K8s `dns://` 种子发现；双层单遍全局路由表消除 O(G) 共享组遍历。
- **安全管线与 SQL 规则引擎**：Auth/ACL 零切换快路径 + JDK 25 虚拟线程 Bulkhead 舱壁执行器 + Caffeine 有界缓存 + Lettuce 长连接池（ACL 合并为单次 `MGET`）；独立 `jmqx-rule` 模块提供编译期无反射 AST 的 EMQX 风格 SQL 规则引擎、声明式 `rules.yaml` 启动加载（`-Djmqx.rules.file`）、Multi-Raft 集群同步（`admin.rules`）、持久化规则存储（`cf_admin`）与隔离微批 Sink（`republish` / `webhook` / `kafka` / `jdbc` / `log`）。
- **可观测与优雅排水**：Micrometer + Prometheus `/metrics`、`/healthz` & `/readyz` 探针、模块化 REST API v2、平滑优雅排水（MQTT 5.0 下发 `DISCONNECT 0x8B`）。

### 模块划分（10 模块）

- `jmqx-common`：通用配置、日志与零分配 `TopicMatcher`
- `jmqx-protocol`：MQTT 协议边界与安全 SPI
- `jmqx-rule`：EMQX 风格 SQL 规则引擎（词法/语法编译、AST 求值、隔离微批 Sink）
- `jmqx-plugin`：Auth / ACL / Bridge 插件实现（含 Caffeine 缓存、Lettuce Redis 与常驻内置数据库）
- `jmqx-cluster`：`ConsensusEngine` SPI、Multi-Raft、多路复用 RPC、条带化数据面与动态成员发现
- `jmqx-core`：Broker 核心（分治路由、会话 `MQueue`、时间轮、统一 9 CF RocksDB、虚拟线程舱壁）
- `jmqx-transport`：Netty 4.2 原生传输工厂与 MQTT / MQTTS / WS / WSS 接入
- `jmqx-bench`：Netty 4.2 + `PooledByteBufAllocator` 压测工具
- `jmqx-app`：启动装配、内嵌控制台、REST API v2、Prometheus `/metrics` 与优雅排水

### 运行角色

- `Core`：Multi-Raft 共识节点与元数据服务入口
- `Replicant`：元数据只读副本，通过多路复用 RPC 与增量流同步，按连接规模横向扩容

也支持仅 Core 组成集群（无 Replicant）。

## 快速开始

### 环境要求

- **JDK 25 LTS**
- Maven 3.9+

### 编译与测试

```bash
mvn -B clean test
```

### 打包可执行 JAR

```bash
mvn -B -pl jmqx-app -am -DskipTests package
```

产物位于 `jmqx-app/target/jmqx-app.jar`。

### 生产推荐启动参数（ZGC + Compact Object Headers）

```bash
java \
  -XX:+UseZGC \
  -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -jar jmqx-app/target/jmqx-app.jar
```

可通过 `-Djmqx.transport.type=auto|io_uring|epoll|kqueue|nio` 显式覆盖原生传输实现（默认 `auto`）。

### 开发态启动

```bash
mvn -pl jmqx-app -am exec:java
```

### Docker 打包与运行

```bash
docker build -t jmqx:2.0.0 .

docker run --rm \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -e JMQX_JAVA_OPTS="-XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.broker.host=0.0.0.0" \
  -v $(pwd)/data:/opt/jmqx/data \
  jmqx:2.0.0
```

### 启动压测工具

```bash
mvn -pl jmqx-bench -am exec:java -Dexec.args="--host=127.0.0.1 --port=1883 --clients=10000 --connectRate=2000 --subscribe=false --publishRate=0"
```

## 可观测性、优雅排水与 REST API v2

默认管理端口 `18081`（控制台地址 `http://127.0.0.1:18081/admin/`，内置 **SQL 规则引擎** 与 **节点运维 / 集群成员 / 优雅排水** 管理页）。

### 无鉴权探针与指标端点

- `GET /healthz`：存活探针，返回 `200 {"status":"UP"}`
- `GET /readyz`：就绪探针，正常返回 `200 {"status":"READY"}`；排水期间返回 `503 {"status":"DRAINING","remainingSessions":...}`
- `GET /metrics`：Prometheus 格式指标（含 `jmqx_*` 业务指标与 `jvm_gc_*` / `jvm_memory_*`）

```bash
curl -s http://127.0.0.1:18081/healthz
curl -s http://127.0.0.1:18081/readyz
curl -s http://127.0.0.1:18081/metrics | grep '^jmqx_'
```

### REST API v2（Basic Auth）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/v2/status` | 节点状态、JDK 版本、连接/会话数、堆内存、排水与规则数 |
| `GET` | `/api/v2/cluster/members` | 当前活跃集群成员与租约信息 |
| `GET` | `/api/v2/rules` | 查询所有规则及匹配/Sink 指标 |
| `POST` | `/api/v2/rules` | 热编译并注册/更新 SQL 规则（语法错误返回 `400`） |
| `DELETE` | `/api/v2/rules/{id}` | 删除指定规则并释放其 Sink 资源 |
| `GET` | `/api/v2/node/drain` | 查询优雅排水进度 |
| `POST` | `/api/v2/node/drain` | 启动优雅排水（可选 `{"ratePerSecond":500}`） |

示例：动态创建 SQL 规则并触发排水：

```bash
# 创建 Republish 规则
curl -u admin:public -X POST http://127.0.0.1:18081/api/v2/rules \
  -H 'Content-Type: application/json' \
  -d '{"id":"high_temp","sql":"SELECT clientid, payload.temp AS temp FROM \"sensors/+/data\" WHERE payload.temp > 80","enabled":true,"sinks":[{"id":"s1","type":"republish","topic":"alerts/${clientid}","qos":1}]}'

# 触发优雅排水（每台节点 500 conn/s 平滑断开，MQTT 5.0 下发 DISCONNECT 0x8B）
curl -u admin:public -X POST http://127.0.0.1:18081/api/v2/node/drain \
  -H 'Content-Type: application/json' \
  -d '{"ratePerSecond":500}'
```

## 集群部署

### 推荐拓扑

- 3 个 Core（奇数节点保证多数派，运行 Multi-Raft 分片）
- N 个 Replicant（按连接规模横向扩容）

### 核心配置（节选）

| 配置项 | 默认值 | 角色 | 说明 |
|---|---:|---|---|
| `jmqx.cluster.role` | `core` | 全部 | 节点角色（`core` / `replicant`） |
| `jmqx.cluster.coreEndpoints` | `127.0.0.1:7800` | 全部 | Core 地址列表（支持静态 `host:port` 与 K8s `dns://service:port`） |
| `jmqx.cluster.raft.groupId` | `jmqx-metadata` | Core | 基础 Raft 组名 |
| `jmqx.cluster.raft.routeShards` | `4` | Core | 路由与 Retained 分片数（与 `sessionShards` 同为 `0` 时退化为单组） |
| `jmqx.cluster.raft.sessionShards` | `4` | Core | 会话分片数 |
| `jmqx.cluster.raft.serverId` | `127.0.0.1:17800` | Core | 当前 Core 的 Raft 监听地址（必须可达，不能为 `0.0.0.0`） |
| `jmqx.cluster.raft.initialConf` | `127.0.0.1:17800` | Core | 初始 Core 成员列表 |
| `jmqx.cluster.message.stripesPerPeer` | `2` | 全部 | 到每个 Peer 的条带化长连接数（按 topic 哈希保序） |
| `jmqx.cluster.membership.enabled` | `true` | 全部 | 是否开启成员租约心跳与动态端点更新 |
| `jmqx.cluster.membership.heartbeatIntervalMs` | `5000` | 全部 | 成员心跳周期 |
| `jmqx.cluster.membership.leaseTtlMs` | `15000` | 全部 | 成员租约过期时间 |
| `jmqx.cluster.nodeDownCleanupDelayMs` | `15000` | Core | Replicant 断链延迟清理窗口 |
| `jmqx.cluster.replay.maxEvents` | `200000` | Core | 元数据重放缓冲上限 |

## 核心配置

配置优先级：`JVM -D` > `jmqx.yaml`（覆盖层） > `config/*.yaml`（模块默认） > 代码默认值

主配置目录：`jmqx-app/src/main/resources/config/`（含 `broker.yaml`、`cluster.yaml`、`retained.yaml`、`rules.yaml` 等）。

统一存储常用参数：

```bash
-Djmqx.storage.rocksdb.path=data/jmqx-rocksdb
-Djmqx.storage.durability=balanced   # strict | balanced | memory_first
```

网络监听常用参数：

```bash
-Djmqx.broker.host=0.0.0.0
-Djmqx.broker.port=1883
-Djmqx.broker.mqtts.enabled=false
-Djmqx.broker.websocket.enabled=true
-Djmqx.broker.websocket.port=8083
-Djmqx.broker.websocket.path=/mqtt
-Djmqx.broker.wss.enabled=false
-Djmqx.transport.type=auto           # auto | io_uring | epoll | kqueue | nio
```

共享订阅常用参数：

```bash
-Djmqx.shared.maxSubscribersPerGroup=1000
-Djmqx.shared.slowConsumerStrikeThreshold=3
```

## 部署与监控

生产级 Kubernetes、监控与 CI 清单：

- Core StatefulSet（3 节点 Multi-Raft + `dns://` 发现 + PVC + `preStop` 优雅排水）：[jmqx-core-statefulset.yaml](deploy/k8s/jmqx-core-statefulset.yaml)
- Replicant Deployment + HPA + MQTT Service：[jmqx-replicant-deployment.yaml](deploy/k8s/jmqx-replicant-deployment.yaml)
- Prometheus `ServiceMonitor`：[prometheus-servicemonitor.yaml](deploy/monitoring/prometheus-servicemonitor.yaml)
- Grafana 监控大盘：[grafana-dashboard.json](deploy/monitoring/grafana-dashboard.json)
- GitHub Actions CI 工作流（JDK 25 测试、Fat JAR 打包与 Docker 验证）：[ci.yml](.github/workflows/ci.yml)
- GitHub Pages 官网自动部署工作流：[pages.yml](.github/workflows/pages.yml)

## 插件与规则引擎能力

- **Auth 类型**：`allow_all` / `built_in_database` / `http` / `redis` / `mysql` / `postgresql`（均支持 Caffeine 有界缓存与快路径）
- **ACL 类型**：`allow_all` / `http` / `file` / `redis`（Redis 单次 `MGET` + Caffeine 有界缓存）
- **Bridge 类型**：`kafka` / `rocketmq` / `mysql`
- **SQL 规则引擎 Sink 类型**：`republish` / `webhook` / `kafka` / `jdbc` / `log`（内置独立有界队列、微批发送、退避重试与死信/丢弃计数；通过 `/api/v2/rules` 创建的规则持久化于 `cf_admin` 列族，重启自动恢复）

## FAQ

### 1. 启动报错 `Unable to make field ... ArrayList.elementData accessible`？

这是 JDK 模块封装导致的反射限制。项目已在 `.mvn/jvm.config` 中内置：

```text
--add-opens=java.base/java.util=ALL-UNNAMED
--add-opens=java.base/java.lang=ALL-UNNAMED
```

使用 `java -jar` 或 IDE 启动时请确保带上以上 VM options（并建议加上 `-XX:+UseZGC -XX:+UseCompactObjectHeaders`）。

### 2. 共享订阅客户端收不到消息？

优先检查：

1. 订阅格式是否为 `$share/{group}/{topicFilter}`
2. 发布 topic 是否匹配 `topicFilter`
3. Auth/ACL 是否放行 SUBSCRIBE 和 PUBLISH
4. 客户端连接是否 active/writable
5. 集群模式下 Multi-Raft 元数据写入与成员发现是否正常

### 3. 如何判断 Linux 下是否已启用 `io_uring` / Epoll？

启动时默认按 `io_uring -> epoll -> kqueue -> nio` 自动探测并记录日志；如需强制指定，传入 `-Djmqx.transport.type=io_uring` 或 `epoll`。

### 4. K8s 中如何实现零中断滚动发布？

1. 配置 `livenessProbe` 指向 `GET /healthz`，`readinessProbe` 指向 `GET /readyz`。
2. 在 `preStop` Hook 中调用 `POST /api/v2/node/drain` 并等待存量连接平滑迁移完成。

## 许可证

见 [LICENSE](LICENSE)。
