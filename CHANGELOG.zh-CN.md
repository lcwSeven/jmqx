# 更新日志

JMQX 的重要功能变更与架构调整都记录在这里。更新日志以[英文版](CHANGELOG.md)为主，本文件是对应的中文版本。

每个版本先列升级提示，然后依次是安全、新增、变更、修复、文档与移除。

## [Unreleased]

### 新增

- **第三方 MQTT 3.1.1 & 5.0 互通测试矩阵**：新增 `PahoMqttInteropTest`（Eclipse Paho MQTT v3/v5，覆盖 TCP + WebSocket + RocksDB 持久化）、`scripts/interop/mqttjs-interop.mjs`（Node.js MQTT.js 5.x，TCP + WebSocket）与 `scripts/interop/mosquitto-interop.sh`（`mosquitto_pub`/`mosquitto_sub` CLI v3.1.1 & v5.0），并全部接入 CI（`build-and-test` 与新增 `interop-and-containers` 任务）。
- **Testcontainers 真实外部组件集成测试**：在 `jmqx-plugin` 新增 `ExternalProvidersTestcontainersTest`（Testcontainers `1.21.4`，`@Testcontainers(disabledWithoutDocker = true)`），基于真实 `redis:7-alpine`、`postgres:16-alpine` 与 `apache/kafka-native:3.8.0` 容器验证 `RedisAuthProvider`/`RedisAclAuthorizer`、`JdbcAuthProvider`/`JdbcBatchedRuleSink` 及 `KafkaBatchedRuleSink`/`KafkaMessageBridge`；CI 强校验 3 项容器测试全部执行且零跳过。
- **可复现压测套件与公开基准报告**：增强 `jmqx-bench`（新增 `--durationSeconds`、`--measureLatency`、`--subscribeMode`、20 Hz 平滑发包节奏、`LatencyTracker` P50/P95/P99/Max 与 `JmqxBenchConfigAndLatencyTest`）；新增一键复现脚本 `scripts/bench/run-reproducible-bench.sh` 与含完整硬件环境、实测数据及互通矩阵的 `docs/BENCHMARKS.md`。
- **Raft 真实压缩快照与日志截断**：新增确定性分片状态机 `CompactedMetadataState`（覆盖全部 10 个元数据命名空间，`session.client` `online` 采用有界 LRU，排除一次性 `kick`/`auth_cache_evict`）与原子写入 + CRC32 校验的 `MetadataSnapshotCodec`（`jmqx-metadata-snapshot.bin`，突破 64 KB `writeUTF` 限制）；已完整接入 `SofaJraftConsensusEngine` 与 `SofaJraftMetadataCommandGateway`（含 `InstallSnapshot` 过期条目补偿删除），默认开启 `snapshotIntervalSecs: 1800` 并暴露 `jmqx_cluster_raft_snapshot_*` Prometheus 指标，配套 `CompactedMetadataStateAndCodecTest` 与 `SofaJraftSnapshotAndChaosTest`。
- **崩溃恢复与 Raft 故障切换测试**：新增 `BrokerRestartRecoveryIntegrationTest`（覆盖 QoS 1/2、Will、Retained、持久会话与离线队列的 RocksDB 重启无损恢复）、`AsyncStoresAndDispatcherTest` 以及 `SofaJraftClusterFailoverTest`（真实 3 节点选主、复制、Leader 宕机切换与重启日志重放）。
- **测试覆盖率强化与 CI 门禁**：新增 `BrokerPropertiesTest`、`RocksDbAdminStateStoreAndCodecTest`、`BuiltInDatabaseUserServiceTest`、`JmqxMetadataProjectionHandlersTest` 与 `AdminApiV1EndToEndTest`（共 221 项测试通过，JaCoCo 总行覆盖率由 54.6% 提升至 65.7%）；新增 `.github/workflows/bench.yml`（JMH 定时/手动回归工作流）并在 `ci.yml` 中启用 60% 总行覆盖率门禁。

### 修复

- 按 MQTT 3.1.1 规范 §3.1.3.1，在 `cleanSession=true` 时允许空 `ClientId` 并由服务端分配唯一标识（`jmqx-<uuid>`），修复 `mosquitto_pub`/`mosquitto_sub -V 311` 未传 `-i` 时的连接拒绝问题；`cleanSession=false` 时的空 `ClientId` 仍返回 `IDENTIFIER_REJECTED`。
- 按 MQTT 5.0 规范 §3.2.2.3.3，在 `CONNACK` 中省略默认值 `RECEIVE_MAXIMUM`（`65535`，缺省即表示 `65535`），修复与 Eclipse Paho MQTT v5 1.2.5 客户端的互通问题（该版本将属性 `0x21` 按有符号 `short` 解析为 `-1`，导致首次发布即报 `MqttException(32202)`）。
- 修复 `RocksDbAdminStateStore.replayPersistedState()` 在重启回放时因 `cluster-config:` 字典序早于 `cluster-summary:` 而先生成占位摘要、导致原集群显示名与 seed 节点被覆盖的问题。

## [1.2.0] - 2027-01-02

本版本带来了零依赖 `jmqx-spi` 插件扩展框架及可运行示例工程、官方生产级 Helm Chart（支持 GHCR OCI 发布）、OpenAPI 3.0.3 接口规范、JMH 微基准测试、Docker Compose 编排、核心大类模块化拆分以及完整的 CI/CD 质量门禁。

### 新增

- **SPI 扩展框架（`jmqx-spi`）**：基于 `ServiceLoader` 的零运行时依赖 Java 25 契约，覆盖 `BrokerLifecycleHook`（无钩子时热路径零分配、单钩子异常隔离）、`MessageBridgePlugin` 与 `RuleSinkPlugin`（自动封装进异步微批 `SpiRuleSinkAdapter`）。
- **独立 SPI 示例工程（`examples/spi-plugin-demo`）**：提供 `AuditLifecycleHook` 与 `ConsoleAlertRuleSinkPlugin` 完整示例、`META-INF/services/` 描述文件、单元测试与 CI 验证。
- **官方 Helm Chart（`deploy/helm/jmqx`）**：包含 Core StatefulSet、Replicant Deployment、Headless/MQTT/Admin Service、可选 Secret/HPA/PDB/ServiceMonitor、`fsGroup: 1000`、`RuntimeDefault` seccomp、ZGC + Compact Object Headers 与 `preStop` 排水；发布流水线自动推送至 `oci://ghcr.io/lcwseven/charts/jmqx`。
- **JMH 微基准测试（`jmqx-bench`）**：新增 `BrokerHotPathBenchmark`，覆盖 `TopicMatcher`、`LocalSubscriptionRegistry` 与 `CompiledRuleSql`。
- **OpenAPI 3.0.3 规范（`docs/openapi.yaml`）**：完整描述探针、鉴权与全部 `/api/v2/*` 接口，并通过 `OpenApiSpecContractTest` 与路由契约校验。
- **Docker Compose 与工程规范**：根目录 `docker-compose.yml`（含 `--profile monitoring`）、`deploy/docker/docker-compose.cluster.yml`（3 Core + 1 Replicant）、Maven Wrapper（`./mvnw`）、`.editorconfig`、`docs/CODE_STYLE.md`、Spotless（`3.12.0`）、Checkstyle、JaCoCo（`0.8.14`）、CodeQL、Dependabot、`CONTRIBUTING.md`、`SECURITY.md`、`CODE_OF_CONDUCT.md` 以及 Issue/PR 模板。
- **多架构容器镜像发布**：发布流水线自动构建并推送 `linux/amd64` 与 `linux/arm64` 镜像至 `ghcr.io/lcwseven/jmqx`。

### 变更

- **核心大类拆分**：重构 `MqttBrokerMessageHandler`（2,799 → 455 行）、`AdminPanelServer`（2,235 → 717 行）与 `JmqxApplication`（2,507 → 508 行），拆分为职责清晰的独立组件。
- **测试覆盖率提升**：全量测试增至 209 项通过，JaCoCo 行覆盖率提升至 54.6%（新增 `NettyMqttTransportTest`、`HttpAuthAndAclProviderTest`、`MessageBridgePipelineTest` 与 SPI 集成测试）。

### 修复

- 使用 `CountDownLatch` 消除 `RuleEngineTest.shouldIsolateSlowSinkAndRenderRepublishTemplateWithoutBlockingCaller` 在 CI 高负载下的时序抖动。

### 文档

- 新增 `docs/SPI_GUIDE.md`、`docs/CODE_STYLE.md`、`jmqx-bench/README.md` 与 `examples/spi-plugin-demo/README.md`，并同步更新中英文 README 与官网文档站至 `v1.2.0`。

## [1.1.0] - 2027-01-02

本版本聚焦协议一致性、可靠性与管理面安全：修复了带流量关机时的 JVM 崩溃、会话接管导致的状态互删、MQTT 5 的多处不一致，并重做了控制台登录。

### 升级提示（从 1.0.0 升级前请阅读）

- **控制台口令**：首次启动若未配置口令（或仍为出厂值 `public`），会生成随机口令并以 WARN 日志打印一次，之后固化到管理状态库；需要固定口令请用 `-Djmqx.admin.auth.password`（**仅首次启动生效**，已有数据目录请在控制台修改）。
- **控制台默认只监听 `127.0.0.1`**（原为 `0.0.0.0`）。Docker 镜像与 Kubernetes 清单已显式设为 `0.0.0.0`；自行暴露到其他网卡前请先改口令并开启 `jmqx.admin.panel.tls.enabled`。
- **控制台登录改为会话 token**：页面登录后浏览器只保存 token（不再保存口令），修改口令会使所有会话失效；脚本与节点上报仍可用 HTTP Basic。
- **跨站请求**：非 GET 的管理 API 请求必须同源且为 JSON 请求体，表单类型的跨站提交返回 403。
- **内部上报接口 `/api/v1/internal/*` 不再匿名可用**：需要管理员凭据或共享密钥 `jmqx.admin.panel.internalToken`（请求头 `X-Jmqx-Internal-Token`）。节点上报默认用本节点配置的管理员账号（HTTP Basic）调用；若管理端口令已在控制台修改，请同步各节点配置或改用 `internalToken`，否则上报会持续收到 401，并且失败会计入登录锁定（按来源地址）。
- **`publish.noLocalEnabled` 默认改为 `false`**：客户端会收到自己发布的消息（MQTT 标准行为）；MQTT 5 的 No Local 订阅选项不受影响。若依赖旧的全局抑制行为请显式设为 `true`。
- **MQTT 3.1.1 `cleanSession=0` 会话默认 7 天后过期**（`jmqx.broker.session.persistentExpirySeconds`，`0` 表示永不过期）。
- **`$SYS/...` 不再被 `#`、`+` 匹配**；订阅 `$SYS/#` 等显式过滤器不受影响。
- **Docker 镜像以非特权用户（uid 1000）运行**：绑定挂载的数据目录需对其可写（`chown -R 1000:1000`），Kubernetes 卷需 `fsGroup: 1000`（随附清单已设置）。
- **Fat jar 不再包含 musl（Alpine）、ppc64le/s390x/riscv64 与 32 位平台的 RocksDB 原生库**，体积由 146 MB 降至 87 MB。
- **根目录示例文件**：删除了 `auth-users.txt`；`acl-rules.txt` 改为无激活规则的模板（原文件末尾的 `allow * * #` 会在启用文件 ACL 时放行全部）。
- **外部认证表中的密码**：JDBC / Redis 认证支持 `pbkdf2-sha256$迭代$盐$hex`、加盐 sha256/sha512/sha1 与 bcrypt 格式，明文仍兼容（改为常量时间比较）。
- **集群**：Raft 快照默认关闭且被引擎拒绝（状态由日志回放重建，此前的空快照会截断日志造成元数据丢失）；`jmqx.cluster.raft.snapshotIntervalSecs` 默认 `0`。

### 安全

- 控制台登录改为会话 token：`POST /api/v1/admin/login` 用用户名/口令换取随机 token（浏览器只在 sessionStorage 保存 token，不再保存口令），之后以 `Authorization: Bearer` 访问；`POST /api/v1/admin/logout` 注销；空闲超过 `jmqx.admin.panel.session.idleTimeoutSeconds`（默认 30 分钟）或自登录起超过 `absoluteTimeoutSeconds`（默认 12 小时）后失效，修改口令会使**全部** token 失效；HTTP Basic 仍可用于脚本与节点上报。
- 登录防爆破：同一来源地址在 `login.windowSeconds` 内登录失败达 `login.maxFailures` 次后锁定，返回 HTTP 429 并带 `Retry-After`（`baseLockSeconds` 起，每再失败一次翻倍，上限 `maxLockSeconds`）；通过 HTTP Basic 猜口令同样计入。锁定按来源地址而非账号，避免第三方用错误口令把真正的管理员锁死。
- 控制台 CSRF 防护：非 GET 的 API 请求必须同源（校验 `Sec-Fetch-Site` / `Origin` / `Host`）且不能是表单类型（`application/x-www-form-urlencoded`、`multipart/form-data`、`text/plain`），否则返回 403。
- 控制台静态资源路径加固：解析并拒绝 `..` 与控制字符，`/admin/%2e%2e/config/admin.yaml` 之类的路径穿越返回 404（此前可能读到 classpath 上的其他资源）。
- 控制台端口支持 TLS：`jmqx.admin.panel.tls.enabled` + `tls.certChainFile` / `tls.privateKeyFile`（PEM，私钥 PKCS#8，可用 `tls.privateKeyPassword` 解锁）。
- 控制台 v1 API 的 JSON 解析由正则改为 Jackson：修复 `\uXXXX`、转义反斜杠、数组元素含逗号等被错误解析的问题。
- JDBC / Redis 认证中保存的密码支持自描述哈希格式：`pbkdf2-sha256$<迭代>$<盐>$<hex>`（推荐）、`sha256$<盐>$<hex>`、`sha512` / `sha1`、bcrypt（`$2a$`/`$2b$`/`$2y$`），逐行迁移即可；明文比较也改为常量时间。内置数据库用户的口令校验全部改为常量时间比较。
- 规则引擎：`regex_match` / `LIKE` 的正则改为缓存（不再每条消息 `Pattern.compile`），畸形正则视为不匹配而不是让整条规则失败；规则 SQL 解析增加 256 层嵌套上限，过深的表达式被拒绝而不是抛 `StackOverflowError`；`replaceRules` 先编译全部规则再替换，单条非法 SQL 不再把规则集清空。
- 根目录示例文件清理：删除没有任何提供方引用的 `auth-users.txt`（含弱口令）；`acl-rules.txt` 改为无激活规则的模板，去掉末尾的 `allow * * #`。
- Docker 镜像以非特权用户 `jmqx`（uid 1000）运行并带 `/healthz` 的 `HEALTHCHECK`；Kubernetes 清单设置 `runAsNonRoot` 与 `fsGroup: 1000`。
- 管理面：
  - `/api/v1/internal/*` 不再跳过鉴权：需管理员凭据，或通过新增的 `jmqx.admin.panel.internalToken`（请求头 `X-Jmqx-Internal-Token`）访问。
  - 请求体新增大小上限 `jmqx.admin.panel.maxRequestBodyBytes`（默认 1 MiB），超出返回 HTTP 413。
  - 控制台默认监听地址由 `0.0.0.0` 改为 `127.0.0.1`；Docker 镜像与 Kubernetes 清单显式设为 `0.0.0.0`，Replicant 的 LoadBalancer Service 不再暴露 18081。
  - 管理员口令比较改为常量时间（`MessageDigest.isEqual`）。
- 认证缓存键由仅 `clientId` 改为 `clientId + username + password`（口令以 SHA-256 摘要参与），修复知道 clientId 即可用任意密码登录、以及一次错误密码可锁定真实客户端的问题。
- `jmqx.auth.chain` / `jmqx.acl.chain` 中出现未知类型时启动失败，不再静默跳过（此前未知类型全部跳过后会退化为 allow_all）。
- 遗嘱主题在 CONNECT 时按 PUBLISH 权限做 ACL 校验，不允许时拒绝连接（MQTT 5 返回 0x87，3.1.1 返回 5）。
- 客户端不得向 `$SYS/`、`$share/` 前缀主题发布（包括 superuser），防止伪造控制台 `$SYS/dashboard` 数据。
- 控制台实时数据连接改用每次启动随机生成的 `dashboardToken`（由 `/api/v1/admin/session` 下发），管理口令在 MQTT 监听端口上不再被接受；`admin-` 前缀的会话只能订阅 `$SYS/dashboard/#`，不能订阅其他主题，也不能发布。
- 首次启动若未显式配置口令（或配置的仍是出厂值 `public`），生成随机管理员口令并以 WARN 日志打印一次；Kubernetes 清单支持通过可选的 `JMQX_ADMIN_PASS` 注入固定口令。
- `$` 前缀主题（如 `$SYS/...`）不再被首层通配符 `#`、`+` 匹配（MQTT-4.7.2-1），对 `#` 订阅者不再泄露 broker 内部事件。本地订阅、全局路由、Retained 索引以及规则引擎、桥接、文件 ACL 的匹配器保持一致；`$SYS/#` 等显式过滤不受影响。

### 新增

- 内部：`AdminConsoleAuth`（控制台认证层：会话 token / Basic / 内部 token / 登录锁定 / CSRF）与 `ShutdownCoordinator`（关机顺序）分别从 `AdminPanelServer` 与 `JmqxApplication` 抽出；`MqttPropertiesCodec` 持久化 MQTT 5 消息属性；`TopicFilterValidator` 统一主题过滤器校验。
- 测试：控制台登录 token / 锁定 / CSRF / 路径穿越 / TLS、集群慢对端背压与续发、Retained 落盘上限、3.1.1 会话过期、规则引擎深度限制与替换原子性、口令哈希格式等回归测试（共 183 个）。
- 测试：进程级“带流量 SIGTERM”测试（真实 JVM、退出码 143、无崩溃日志）、MQTT 5 线缆级一致性测试，以及会话接管、异步存储顺序、WebSocket 握手/分帧、慢消费者背压等回归测试。
- 新增 `.mvn/jvm.config`，内置 JDK 17 起需要的 `--add-opens` 兼容参数。

### 变更

- Fat jar 由 146 MB 缩至 87 MB：不再打包 ppc64le / s390x / riscv64 / 32 位 / musl 的 RocksDB 原生库与未使用的 QUIC（HTTP/3）原生库；支持平台为 glibc Linux（amd64 / aarch64）、macOS 与 Windows，Alpine 镜像需自行从源码构建。
- 控制台内置用户列表新增“密码哈希”列（是否加盐、PBKDF2 迭代次数），使用快速摘要算法时提示切换到 pbkdf2 / bcrypt。
- 集群元数据路径切换为 `Raft-only`，移除内存伪集群网关。
- 共享订阅链路升级为“两级轮询”语义：
  - 先轮询节点
  - 再轮询节点内客户端
- 集群消息转发帧增加投递计划语义（普通订阅 + 共享组集合）。
- `PUBLISH` 路由改为始终查询本地订阅表，避免全局路由传播窗口导致本地漏投递。
- **行为变更**：`jmqx.broker.publish.noLocalEnabled` 默认值由 `true` 改为 `false`。此前默认对所有客户端抑制回环——客户端收不到自己发布的消息，不符合 MQTT 规范；现在 MQTT 5 的 No Local 订阅选项始终生效，未设置该选项的订阅与 MQTT 3.1.1 客户端会收到自己发布的消息。依赖旧行为的部署请显式设为 `true`。

### 修复

- MQTT 5 协议正确性：
  - 同一 clientId 被新连接接管时，旧的 MQTT 5 连接先收到 DISCONNECT `0x8E`（Session taken over），其遗嘱消息、断连事件与缓存清理按“非正常断开”处理且只执行一次。
  - 会话恢复时出站 inflight 消息遵守客户端的 Receive Maximum，超出部分等窗口释放后再发；入站 QoS 2 状态的恢复同样受限。
  - UNSUBACK 返回每个主题的 reason code（成功为 0），此前 payload 为空。
  - Retained 消息回放时保留 RETAIN 标志（MQTT-3.3.1-9），此前 QoS 也会在回放时丢失。
  - SUBSCRIBE 的主题过滤器按 MQTT-4.7.3 / 4.8.2 校验，非法过滤器返回 `0x8F`（`$share` 的组名或过滤器非法返回 `0x9E`/`0x8F`）；PUBLISH 的空主题名返回 DISCONNECT `0x82` 并断开。
  - 入站 QoS 2 状态与离线队列消息携带 MQTT 5 属性（payload 格式、消息过期、content type、response topic、correlation data、用户属性）并按消息过期丢弃；跨节点复制的 Retained 命令携带过期时间。
  - 全局订阅表中共享组的 key 加入组名长度前缀，修复 `a`+`bc` 与 `ab`+`c` 两组哈希到同一条目。
  - QoS 1/2 重试耗尽后放弃的消息计数（`jmqx_broker_inflight_abandoned_after_retries`）并打 WARNING 日志，不再静默丢弃。
- 集群转发背压：对端停止读取时，帧按条带排队（每条带最多 10000 帧）并在通道可写后续发，超限才丢弃并计数（`jmqx_cluster_frames_dropped_slow_peer`）；此前写缓冲无界增长。
- 集群转发的连接竞态：连接完成回调与发送线程争用条带锁时，可能为同一条带建立第二条连接，同一主题的帧被分流到两条 TCP 连接而乱序；现在只有不存在进行中的连接时才发起新连接。
- MQTT 3.1.1 的持久会话（`cleanSession=0`）此前永不过期，现在默认 7 天后过期（`jmqx.broker.session.persistentExpirySeconds`，`0` 表示永不过期）；MQTT 5 会话仍以其 Session Expiry Interval 为准。
- Retained 的落盘上限：`jmqx.retained.maxPersistedEntries` / `maxPersistedBytes` 此前只约束热缓存，磁盘上的 retained 集合可以无限增长；现在同样受限，`evict_lru` 会把最久未使用的消息从磁盘上删除（不会淘汰正在写入的主题）。
- RocksDB 写失败不再只有日志：累计到指标 `jmqx_storage_rocksdb_write_failures`（首次及之后每 100 次打 SEVERE 日志）；新增 `jmqx_retained_rejected_capacity` / `jmqx_retained_rejected_too_large` / `jmqx_broker_publish_dropped_not_writable` 指标。
- 空闲实例关机耗时：集群传输、元数据网关、Replicant 同步客户端与端点服务器关闭 EventLoop 时不再等待 2 秒静默期，SIGTERM 到退出约 0.5 秒。
- `ChainedAclAuthorizer.close()` 现在关闭链上的每个 ACL 提供方（此前 Redis 连接池、HTTP 客户端在关闭时泄漏），单个提供方关闭失败不影响其余。
- 优雅关机不再崩溃：此前 shutdown hook 先释放 RocksDB 再停止网络端点，带流量 SIGTERM 时协议线程会在已释放的原生句柄上调用 RocksDB，导致 JVM SIGSEGV。现在先停止端点并等待 EventLoop 终止，再依次关闭 handler、集群组件、存储，RocksDB 引擎最后释放；每一步独立隔离，任一步失败不影响后续清理。
- 异步存储执行器关闭后不再回退为同步写（这是上述崩溃的直接触发路径）。
- `exceptionCaught` 不再单独触发断连清理，并对每个连接的断连清理做幂等保护，修复遗嘱消息重复发布。
- MQTT 5 CONNECT 中 Session Expiry Interval `0xFFFFFFFF`（永不过期）被解析为 0、导致断连后会话被立即清除的问题。
- 异步存储写入按 `clientId` 绑定到固定工作线程：同一客户端的 QoS 1/2 inflight 与遗嘱写入不再因跨线程乱序而丢失或“复活”。
- 下发离线队列中的消息时，队列副本改为在 inflight 记录落盘之后才删除（QoS 1 的异步落盘由同一工作队列保证顺序），关闭“崩溃时两处同时丢失”的窗口。
- 同一 clientId 被新连接接管时，旧连接的断连清理与新建会话串行化，并且只有旧会话仍是当前会话时才删除：修复旧连接清理误删新会话、清空新会话状态、订阅泄漏；客户端在会话过期前重连时，过期回调不再清除其状态。
- 全局订阅表中的共享组映射改为并发容器（原 `HashMap` 会在无锁的乐观读路径上被并发修改）。
- WebSocket 端点：握手路径支持查询串（`/mqtt?username=...`，此前这类请求得不到响应直至客户端超时）；其他路径返回 404、非升级请求返回 426；分片的 WebSocket 消息会被重组后再交给 MQTT 解码；单帧上限由 64 KiB 提高到与 MQTT 报文上限一致。
- MQTT 5：对未知 packet id 的 PUBREL 回复 PUBCOMP `0x92`；已建立连接上的第二个 CONNECT 回复 DISCONNECT `0x82` 并断开（此前会重走连接流程，连接被自身关闭且客户端得不到原因）。
- 慢消费者背压：订阅者 socket 缓冲区超过高水位时，QoS 0 消息丢弃并计数（`PublishRouter#qos0DroppedNotWritable`），QoS 1/2 消息进入会话队列，缓冲区可写后继续发送；此前写缓冲会无界增长。
- 集群元数据：禁用会截断 Raft 日志的空快照；Replicant 每次连接 Core 都先收到全量路由快照再进入增量流，修复日志被截断后重连节点丢失路由；节点路由按成员租约判断下线后再清理；Replicant 重连后重新注册本地路由。
- 修复 ACL 判断命名语义歧义（`allowed` -> `isDenied`）。
- 修复 Replicant 元数据提交失败时的本地 fallback 一致性风险。
- 接入节点下线延迟清理流程，避免僵尸路由长期残留。

### 文档

- 配置参考：新增控制台 TLS / 会话 / 登录锁定配置、`jmqx.broker.session.persistentExpirySeconds`、`jmqx.retained.maxPersistedEntries` / `maxPersistedBytes`，补齐存储与持久化（`jmqx.storage.*`）、节点上报（`jmqx.admin.*`）、内置数据库认证、集群异步转发与成员租约、桥连接池等此前未记录的键；JDBC / Redis 存储密码的哈希格式说明。
- 模块数更正为 9 个 Maven 模块；设计文档注明 `jmqx-session` / `jmqx-router` 等为逻辑子系统而非模块；环境要求统一为 JDK 25。
- `docs/README.md` 索引补齐企业路线图（原重复的 `06-` 编号改为 `11-`）与 30 万连接里程碑文档。
- 控制台文档新增登录与会话说明（token、锁定、CSRF、Basic）及 `/admin/login` / `logout` / `session` / `password` 接口；README 说明镜像以非特权用户运行与 fat jar 的原生库范围。
- 配置参考：移除从未生效的 `jmqx.auth.type`、`jmqx.auth.db.*`，改为实际读取的 `jmqx.auth.mysql.*` / `jmqx.auth.postgresql.*`；新增管理控制台配置章节。
- 配置参考新增 `jmqx.broker.publish.noLocalEnabled`；控制台文档说明鉴权链 / ACL 链只在首次启动时从本地配置导入，之后以管理状态库为准。
- 文档体系升级为中文分册：
  - 概念与架构
  - 部署与运维
  - 最佳实践
  - 配置项完整参考
  - 集群故障演练手册
- 新增 `docs/README.md` 文档索引页。

### 移除

- 清理集群模块中的未使用代码与无效兜底路径，包括 `InMemoryMetadataCommandGateway`、`NoopMetadataCommandGateway` 与 `NoopMetadataReplicator`。

## [1.0.0] - 初始里程碑

### 能力

- MQTT/MQTTS/WS/WSS 基础接入。
- 会话管理、订阅管理、基础路由。
- Retained 消息存储（RocksDB）。
- Auth/ACL 插件化（allow_all/http/file/redis/db）。
- 基础消息桥接（Kafka/RocketMQ/MySQL）。

[Unreleased]: https://github.com/lcwSeven/jmqx/compare/v1.2.0...HEAD
[1.2.0]: https://github.com/lcwSeven/jmqx/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/lcwSeven/jmqx/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/lcwSeven/jmqx/releases/tag/v1.0.0
