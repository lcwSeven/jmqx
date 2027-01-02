---
sidebar_position: 3
title: "发布历史与升级指南"
description: "JMQX 发布历史（v1.0.0–v1.2.0）、破坏性变更核对清单、密码哈希迁移以及基于 /api/v2/node/drain 的零停机滚动升级操作手册。"
---

本页记录 JMQX 的版本演进、各版本间的破坏性变更与行为变更清单，并提供适用于单节点与 Core/Replicant 集群的安全零停机滚动升级流程。

## 1. 发布历史与升级建议 {#release-history}

| 版本 | 核心亮点 | 升级建议 |
| --- | --- | --- |
| **`v1.2.0`** *（2027-01-02）* | 零依赖 `jmqx-spi` 扩展模块与 `examples/spi-plugin-demo`；官方生产级 Helm OCI Chart（`oci://ghcr.io/lcwseven/charts/jmqx`）；OpenAPI 3.0.3 契约（`docs/openapi.yaml` / `/api`）；JMH `jmqx-bench` 微基准测试；Docker Compose 编排；多架构镜像发布（`linux/amd64`、`linux/arm64`）。 | 与 `v1.1.0` **平滑兼容（drop-in）**。建议所有需要 Helm OCI、OpenAPI 或自定义 SPI 插件的集群升级。 |
| **`v1.1.0`** *（2027-01-02）* | 控制台会话 Token 登录、失败锁定、CSRF、TLS 与默认回环绑定；`/api/v1/internal/*` 强制鉴权；MQTT 5.0 一致性与会话接管修复；优雅停机 `SIGSEGV` 修复；`publish.noLocalEnabled` 默认改为 `false`；MQTT 3.1.1 7 天会话过期；`$SYS/` 通配符隔离；非 root Docker uid `1000`；`87 MB` 仅 glibc Fat JAR。 | 相对 `v1.0.0` **包含破坏性与安全默认值变更**，升级前请逐项核对第 2 节清单。 |
| **`v1.0.0`** *（初始里程碑）* | MQTT / MQTTS / WS / WSS 接入、会话与订阅路由、RocksDB 保留消息存储、可插拔 Auth/ACL（`allow_all`/`http`/`file`/`redis`/`db`）及基础 Kafka/RocketMQ/MySQL 桥接。 | 初始基线；直接升至 `v1.2.0` 时需一并应用 `v1.0.0 → v1.1.0` 全部注意事项。 |

:::note[`main` 分支 `1.2.0` 之后的增强]
当前未发布更新包含：**压缩并经 CRC32 校验的 Raft 快照**（重新启用默认 `jmqx.cluster.raft.snapshotIntervalSecs: 1800` 及 `jmqx_cluster_raft_snapshot_*` 指标）、MQTT 3.1.1 空 `clientId` 自动分配（`jmqx-<uuid>`）、从 MQTT 5.0 `CONNACK` 中省略默认 `RECEIVE_MAXIMUM`（`65535`）以兼容 Eclipse Paho v5 `1.2.5`，以及自动化第三方客户端与 Testcontainers CI 集成测试。
:::

## 2. 破坏性变更与行为变更核对清单 {#breaking-changes}

### `v1.0.0 → v1.1.0` 破坏性与行为变更

从 `v1.0.0` 升级至 `v1.1.0` 或直接升至 `v1.2.0` 前，请逐条核对以下事项：

1. **控制台首次启动生成随机密码**：若未配置密码（或仍为出厂值 `public`），首次启动会生成随机密码、在 `WARN` 日志中打印**一次**并持久化至管理状态库。`-Djmqx.admin.auth.password` **仅在首次启动时生效**；已有数据目录请在控制台内修改密码。
2. **端口 `18081` 默认绑定 `127.0.0.1`**：`jmqx.admin.panel.host` 默认值由 `0.0.0.0` 收敛为 `127.0.0.1`。官方 Docker 镜像与 Kubernetes 清单会显式设置为 `0.0.0.0`；对外暴露前请修改密码并启用 `jmqx.admin.panel.tls.enabled: true`。
3. **会话 Token 登录、防爆破锁定与 CSRF**：`POST /api/v1/admin/login` 返回 `Authorization: Bearer` 会话 Token（默认空闲 30 分钟 / 绝对 12 小时过期，改密会使**所有** Token 失效）。按源 IP 对失败登录（含 HTTP Basic）触发 HTTP `429` 锁定；非 GET 管理接口要求同源且使用 JSON，跨站表单请求返回 `403`。
4. **`/api/v1/internal/*` 不再匿名开放**：必须携带管理员凭证或共享密钥 `jmqx.admin.panel.internalToken`（请求头 `X-Jmqx-Internal-Token`）。若在控制台改过管理员密码，请同步更新各节点上报配置或改用 `internalToken`，否则持续 `401` 会触发按 IP 锁定。
5. **`jmqx.broker.publish.noLocalEnabled` 默认由 `true` 改为 `false`**：客户端默认可以收到自己发布的消息（符合标准 MQTT 行为）。MQTT 5.0 的 `No Local (NL=1)` 订阅选项不受影响；仅当业务强依赖旧的全局抑制行为时才需显式设为 `true`。
6. **MQTT 3.1.1 持久会话默认 7 天过期**：`cleanSession=0` 会话由永不过期改为默认 `604800` 秒过期（`jmqx.broker.session.persistentExpirySeconds`；设为 `0` 表示永不过期）。MQTT 5.0 会话仍遵循自身的 `Session Expiry Interval`。
7. **`$SYS/` 通配符隔离（MQTT-4.7.2-1）**：顶层 `#` 与 `+` 不再匹配 `$SYS/...`，显式订阅 `$SYS/#` 不受影响。任何客户端（包括超级用户）均不能向 `$SYS/` 或 `$share/` 发布消息。
8. **Docker 以非 root 用户 uid `1000`（`jmqx`）运行**：宿主机 bind mount 数据目录需调整归属（`chown -R 1000:1000 <data-dir>`），Kubernetes 卷需设置 `fsGroup: 1000`（官方 Helm Chart 与清单已内置）。
9. **Fat JAR 体积由 `146 MB` 降至 `87 MB`（仅 glibc）**：移除了 Alpine/`musl`、`ppc64le`、`s390x`、`riscv64` 与 32 位平台的 RocksDB 原生库（以及未使用的 QUIC 原生库）。预构建产物仅支持 glibc Linux（`amd64`/`arm64`）、macOS 与 Windows；Alpine 环境需从源码构建。
10. **清理仓库根目录示例文件**：删除了弱密码示例文件 `auth-users.txt`；`acl-rules.txt` 改为不含有效规则的模板，移除了末尾危险的 `allow * * #`。
11. **JDBC / Redis 密码哈希格式**：外部认证表支持自描述哈希以便逐行平滑迁移：`pbkdf2-sha256$<iterations>$<salt>$<hex>`（推荐）、`sha256$<salt>$<hex>`、`sha512$<salt>$<hex>`、`sha1$<salt>$<hex>` 与 bcrypt（`$2a$` / `$2b$` / `$2y$`）。明文密码仍兼容且已改为恒定时间比较。
12. **跨版本 Raft 快照说明**：`v1.1.0` 为避免空快照截断日志而默认禁用快照（`snapshotIntervalSecs: 0`）。当前 `main` 分支已实现压缩且带 CRC32 校验的快照（`jmqx-metadata-snapshot.bin`），默认恢复为 `snapshotIntervalSecs: 1800`。

:::warning[启动前检查 `jmqx.auth.chain` / `jmqx.acl.chain`]
自 `v1.1.0` 起，认证链或授权链中出现未知 provider 类型会直接导致启动失败，而不再被静默跳过。滚动生产节点前请核验安全 YAML 配置。
:::

### `v1.1.0 → v1.2.0` 升级说明

`v1.2.0` 对 `v1.1.0` 的配置文件与 RocksDB 数据目录**完全平滑兼容**：

- **SPI 插件（`jmqx-spi`）**：通过 `META-INF/services/` 扩展 `BrokerLifecycleHook`、`MessageBridgePlugin` 与 `RuleSinkPlugin`（参见 [SPI 插件](../features/spi-plugins.md) 与 `examples/spi-plugin-demo`）。
- **官方 Helm OCI Chart**：通过 `oci://ghcr.io/lcwseven/charts/jmqx`（`1.2.0`）部署与升级 Kubernetes，默认包含 `fsGroup: 1000`、`RuntimeDefault` seccomp、ZGC + 紧凑对象头以及 `preStop` 摘流。参见 [Kubernetes 与 Helm](../deployment-and-ops/kubernetes-and-helm.md)。
- **OpenAPI 3.0.3 与 JMH**：访问 `/api`（`docs/openapi.yaml`）查阅完整 REST 契约，并使用 `jmqx-bench`（`BrokerHotPathBenchmark`）执行热路径回归测试。
- **多架构镜像**：`ghcr.io/lcwseven/jmqx` 同时发布 `linux/amd64` 与 `linux/arm64` 镜像。

## 3. 集群安全滚动升级流程 {#rolling-upgrade}

对 Core + Replicant 集群执行零停机升级时，务必严格遵循以下顺序：**先 Replicant → 再逐个 Core Follower → 最后 Core Leader**。

```mermaid
flowchart LR
  A["升级前检查 (备份、uid 1000、多数派健康)"] --> B["1. 摘流并升级 Replicant (分批执行)"]
  B --> C["2. 摘流并升级 Core Follower (逐台执行)"]
  C --> D["3. 摘流并升级 Core Leader (触发自动选主)"]
  D --> E["验证 /readyz、/api/v2/cluster/members 与 /metrics"]
```

### 分步可执行操作手册

#### 0. 升级前检查（从 `v1.0.0` 升级时必做）

```bash title="检查数据目录权限并查看当前集群 Leader"
# 从 v1.0.0 升级 Docker bind mount 宿主机目录时执行：
chown -R 1000:1000 /srv/jmqx/data

# 查看集群成员并确认 Core Leader 与 Follower
curl -fsS -u "admin:<password>" \
  "http://<core-node>:18081/api/v2/cluster/members" | jq .
```

#### 1. 对目标节点发起平滑摘流（先 `Replicant`，再各 `Core` Follower，最后 `Core` Leader）

```bash title="触发平滑摘流（/readyz 返回 503，MQTT 5.0 下发 DISCONNECT 0x8B）"
curl -fsS -X POST -u "admin:<password>" \
  -H "Content-Type: application/json" \
  -d '{"ratePerSecond": 500}' \
  "http://<target-node>:18081/api/v2/node/drain" | jq .
```

预期响应结构：

```json
{
  "draining": true,
  "initialSessions": 4200,
  "remainingSessions": 4200,
  "startedAtMs": 1767360000000,
  "completedAtMs": 0
}
```

#### 2. 等待摘流完成并确认 `/readyz` 返回 `503`

```bash title="轮询摘流状态与就绪探针"
# 确认负载均衡器已停止导入新连接（预期输出 503）
curl -o /dev/null -s -w "%{http_code}\n" "http://<target-node>:18081/readyz"

# 轮询直至 remainingSessions 降至 0 且 completedAtMs > 0
curl -fsS -u "admin:<password>" \
  "http://<target-node>:18081/api/v2/node/drain" | jq .
```

#### 3. 停机、替换二进制/镜像、启动并确认恢复健康

```bash title="确认节点健康回归后再处理下一台"
# 使用 v1.2.0 重启后检查：
curl -fsS "http://<target-node>:18081/readyz"
curl -fsS -u "admin:<password>" \
  "http://<target-node>:18081/api/v2/status" | jq .
```

按步骤 1–3 依次完成其余 Replicant、各个 Core Follower，最后升级 Core Leader（摘流并重启 Leader 后，存活的 Core 节点会自动选举出新 Leader）。

## 4. 关键升级参数与观测指标 {#upgrade-metrics}

| 参数 / 指标 | 默认值 / 类型 | 升级期间作用 |
| --- | --- | --- |
| `jmqx.admin.panel.internalToken` | `""` | 推荐用于节点间 `/api/v1/internal/*` 上报的共享密钥请求头（`X-Jmqx-Internal-Token`）。 |
| `jmqx.admin.panel.session.idleTimeoutSeconds` / `absoluteTimeoutSeconds` | `1800` / `43200` | 会话 Token 过期时间；Token 仅存内存，重启后控制台需重新登录。 |
| `jmqx.admin.panel.login.maxFailures` / `baseLockSeconds` / `maxLockSeconds` | `5` / `30` / `600` | 按源 IP 防爆破锁定阈值（统计窗口 `windowSeconds: 60`）。 |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800`（`v1.1.0` 为 `0`） | 压缩 Raft 快照周期（`0` 表示禁用）。 |
| `jmqx_node_draining` | Gauge | 发起 `POST /api/v2/node/drain` 后由 `0 → 1`。 |
| `jmqx_connections_active` | Gauge | 观察连接数按 `ratePerSecond` 平滑降至 `0`。 |
| `jmqx_cluster_members_active` | Gauge | 每次节点重启后确认成员数恢复至完整集群规模。 |
| `jmqx_cluster_raft_snapshot_save_failure` | Gauge | 应始终为 `0`；出现任何非零增长请立即排查。 |
| `jmqx_storage_rocksdb_write_failures` | Gauge | 升级前后均应保持为 `0`。 |

## 5. 回滚注意事项与运维陷阱 {#rollback}

- **严禁同时升级多个 Core 节点**：在 3 节点 Core 集群中同时停止 2 台会直接丢失多数派。务必确认上一台节点 `/readyz` 恢复 `200` 且 `jmqx_cluster_members_active` 回到正常值后再操作下一台。
- **避免修改管理密码后触发 `401` 锁定循环**：若旧节点上报器仍使用旧密码通过 HTTP Basic 访问 `/api/v1/internal/*`，持续的 `401` 会触发按源 IP 的 `429` 锁定。集群上报建议统一使用 `jmqx.admin.panel.internalToken`。
- **重启后控制台 Token 失效**：会话 Token 仅保存在内存中，节点重启会使浏览器登录态退出，但不会影响已连接的 MQTT 设备。
- **Raft 快照降级提示**：若在新版本开启了压缩 Raft 快照（`snapshotIntervalSecs > 0`），请勿在保留原 `data/raft-metadata` 的情况下直接回退到 `v1.1.0`（`v1.1.0` 会拒绝加载 Raft 快照），需先清空/重新同步该节点的 Raft 元数据目录。
- **优雅停机安全性**：自 `v1.1.0` 起，`ShutdownCoordinator` 会先停止网络端点并等待 EventLoop 完全退出，**最后**再关闭 RocksDB，彻底消除了流量下收到 `SIGTERM` 时触发 JVM `SIGSEGV` 崩溃的风险。
