# Changelog

本文档记录 JMQX 的重要功能变更与架构调整。

## [Unreleased]

### 安全

- 管理面：
  - `/api/v1/internal/*` 不再跳过鉴权：需管理员凭据，或通过新增的 `jmqx.admin.panel.internalToken`（请求头 `X-Jmqx-Internal-Token`）访问。
  - 请求体新增大小上限 `jmqx.admin.panel.maxRequestBodyBytes`（默认 1 MiB），超出返回 HTTP 413。
  - 控制台默认监听地址由 `0.0.0.0` 改为 `127.0.0.1`；Docker 镜像与 Kubernetes 清单显式设为 `0.0.0.0`，Replicant 的 LoadBalancer Service 不再暴露 18081。
  - 管理员口令比较改为常量时间（`MessageDigest.isEqual`）。
- 认证缓存键由仅 `clientId` 改为 `clientId + username + password`（口令以 SHA-256 摘要参与），修复知道 clientId 即可用任意密码登录、以及一次错误密码可锁定真实客户端的问题。
- `jmqx.auth.chain` / `jmqx.acl.chain` 中出现未知类型时启动失败，不再静默跳过（此前未知类型全部跳过后会退化为 allow_all）。
- 遗嘱主题在 CONNECT 时按 PUBLISH 权限做 ACL 校验，不允许时拒绝连接（MQTT 5 返回 0x87，3.1.1 返回 5）。
- 客户端不得向 `$SYS/`、`$share/` 前缀主题发布（包括 superuser），防止伪造控制台 `$SYS/dashboard` 数据。

### 修复

- 优雅关机不再崩溃：此前 shutdown hook 先释放 RocksDB 再停止网络端点，带流量 SIGTERM 时协议线程会在已释放的原生句柄上调用 RocksDB，导致 JVM SIGSEGV。现在先停止端点并等待 EventLoop 终止，再依次关闭 handler、集群组件、存储，RocksDB 引擎最后释放；每一步独立隔离，任一步失败不影响后续清理。
- 异步存储执行器关闭后不再回退为同步写（这是上述崩溃的直接触发路径）。
- `exceptionCaught` 不再单独触发断连清理，并对每个连接的断连清理做幂等保护，修复遗嘱消息重复发布。
- MQTT 5 CONNECT 中 Session Expiry Interval `0xFFFFFFFF`（永不过期）被解析为 0、导致断连后会话被立即清除的问题。

### 文档

- 配置参考：移除从未生效的 `jmqx.auth.type`、`jmqx.auth.db.*`，改为实际读取的 `jmqx.auth.mysql.*` / `jmqx.auth.postgresql.*`；新增管理控制台配置章节。

### 新增

- 文档体系升级为中文分册：
  - 概念与架构
  - 部署与运维
  - 最佳实践
  - 配置项完整参考
  - 集群故障演练手册
- 新增 `docs/README.md` 文档索引页。
- 新增 `.mvn/jvm.config`，内置 JDK 17 `--add-opens` 兼容参数。

### 变更

- 集群元数据路径切换为 `Raft-only`，移除内存伪集群网关。
- 共享订阅链路升级为“两级轮询”语义：
  - 先轮询节点
  - 再轮询节点内客户端
- 集群消息转发帧增加投递计划语义（普通订阅 + 共享组集合）。
- `PUBLISH` 路由改为始终查询本地订阅表，避免全局路由传播窗口导致本地漏投递。

### 修复

- 修复 ACL 判断命名语义歧义（`allowed` -> `isDenied`）。
- 修复 Replicant 元数据提交失败时的本地 fallback 一致性风险。
- 接入节点下线延迟清理流程，避免僵尸路由长期残留。
- 清理集群模块中的未使用代码与无效兜底路径。

### 移除

- 移除：
  - `InMemoryMetadataCommandGateway`
  - `NoopMetadataCommandGateway`
  - `NoopMetadataReplicator`

## [1.0.0] - 初始里程碑

### 能力

- MQTT/MQTTS/WS/WSS 基础接入。
- 会话管理、订阅管理、基础路由。
- Retained 消息存储（RocksDB）。
- Auth/ACL 插件化（allow_all/http/file/redis/db）。
- 基础消息桥接（Kafka/RocketMQ/MySQL）。

