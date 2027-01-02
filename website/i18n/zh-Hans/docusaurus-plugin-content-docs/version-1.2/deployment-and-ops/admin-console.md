---
sidebar_position: 4
title: "管理控制台与安全架构"
description: "配置、加固与运维内嵌式 JMQX 管理控制台，涵盖会话令牌、防爆破锁定、CSRF 防护、TLS、集中式集群视图及核心页面导览。"
---

JMQX 管理控制台内嵌于每个 `jmqx-app` 进程中，默认监听 `18081` 端口（访问路径 `/admin/`）。无需额外部署独立的管控服务，即可提供实时集群视图、客户端与会话查询、SQL 规则热管理、动态认证/ACL 管理、实时日志追踪以及优雅排水控制。

## 1. 访问与安全架构 {#console-security}

由于控制台默认未开启 TLS，`config/admin.yaml` 默认仅绑定 `127.0.0.1:18081`。容器镜像与 Kubernetes 清单会显式绑定 `0.0.0.0` 并依赖集群内网隔离；只要将控制台暴露到回环地址之外，请务必启用 HTTPS 并通过管理网段或 VPN 限制访问来源。

```mermaid
flowchart LR
  Browser["运维浏览器"] -->|"HTTPS :18081/admin/"| TLS["TLS 与 Host 校验"]
  TLS --> CSRF["CSRF 防护 (Sec-Fetch-Site / Origin / Content-Type)"]
  CSRF --> Auth["认证层 (AdminConsoleAuth)"]
  Auth -->|"POST /api/v1/admin/login"| Login["LoginThrottle (60s 内失败 5 次锁定)"]
  Login -->|"200 Bearer 令牌"| Sess["AdminSessionStore (内存存储, 上限 100)"]
  Rep["集群节点上报器"] -->|"X-Jmqx-Internal-Token 或 Basic"| Internal["/api/v1/internal/*"]
  Sess --> Store["RocksDB 管理状态库 (data/admin-state-rocksdb)"]
  Internal --> Store
```

### 默认认证与首次启动密码

当进程针对空目录 `data/admin-state-rocksdb` **首次启动**时，JMQX 会校验 `jmqx.admin.auth.password`：

- 若仍保持 `config/admin.yaml` 中的出厂占位值 `public`，`BrokerControlPlaneBootstrap` 会自动将其替换为 **256 位密码学随机十六进制令牌**，并在日志中以 `WARN` 级别**仅打印一次**：

```text
WARN  JMQX admin console: generated initial password for user 'admin': <64-hex-chars>  (change it in the console, or set -Djmqx.admin.auth.password to choose your own)
```

- 在自动化部署中如需指定初始密码，请在**首次启动前**传入 `-Djmqx.admin.auth.password=<secret>`（或直接修改 `config/admin.yaml` 中的 `jmqx.admin.auth.password`）。
- 一旦写入 `data/admin-state-rocksdb`，持久化密码将始终生效——后续重启时修改 YAML 文件或 JVM 参数均**不会覆盖**已存密码。

### 会话令牌、防爆破锁定、CSRF、请求体限制与 TLS

`config/admin.yaml` 中的每项控制面安全策略均直接对应 `AdminPanelServer`、`AdminConsoleAuth` 与 `LoginThrottle`：

| 安全控制项 | 配置键 | 默认值 | 行为说明 |
| --- | --- | --- | --- |
| 监听地址与端口 | `jmqx.admin.panel.host` / `port` | `127.0.0.1` / `18081` | 默认仅监听本机回环地址，控制台入口为 `http://127.0.0.1:18081/admin/`。 |
| 控制台基础路径 | `jmqx.admin.panel.basePath` | `/admin` | 访问 `/` 会自动重定向至 `<basePath>/`。 |
| 会话空闲超时 | `jmqx.admin.panel.session.idleTimeoutSeconds` | `1800` | 滑动空闲过期时间（30 分钟）。令牌仅保存在内存中，节点重启后所有登录态失效。 |
| 会话绝对超时 | `jmqx.admin.panel.session.absoluteTimeoutSeconds` | `43200` | 最长会话生命周期（12 小时），与操作活跃度无关。 |
| 最大并发会话 | `jmqx.admin.panel.session.maxSessions` | `100` | 内存中同时保留的不透明 `Bearer` 令牌上限。 |
| 密码轮换 | `PUT /api/v1/admin/password` | 开启 | 更新持久化密码并**立即吊销全部活跃会话令牌**。 |
| 防爆破锁定阈值 | `jmqx.admin.panel.login.maxFailures` / `windowSeconds` | `5` / `60` | 按客户端 IP 统计失败次数（HTTP Basic 认证与改密时的旧密码校验同样计入），并叠加全局防分布式撞库保护。 |
| 锁定退避策略 | `jmqx.admin.panel.login.baseLockSeconds` / `maxLockSeconds` | `30` / `600` | 触发锁定后返回 HTTP `429` 与 `Retry-After` 响应头，初始锁定 `30s`，之后每次失败翻倍，上限 `600s`；登录成功即清除该 IP 记录。 |
| CSRF 防护 | 内置（`AdminConsoleAuth.isCrossSiteRequest`） | 始终开启 | 非 `GET`/`HEAD`/`OPTIONS` 的 API 请求若 `Sec-Fetch-Site` 为跨站、`Origin` 与 `Host` 不一致，或 `Content-Type` 为表单/`multipart`/`text/plain`，直接返回 HTTP `403`。请使用 `application/json`。 |
| 请求体上限 | `jmqx.admin.panel.maxRequestBodyBytes` | `1048576`（1 MiB） | 超限请求直接返回 HTTP `413` 并附带 `Connection: close`。 |
| 控制台 TLS | `jmqx.admin.panel.tls.enabled` | `false` | 使用 PEM 证书（`certChainFile`、`privateKeyFile`、`privateKeyPassword`）在 `18081` 端口原生启用 HTTPS。 |

:::info[仪表盘实时数据令牌]
管理员登录后，浏览器仅保存不透明的 `Authorization: Bearer` 会话令牌，而不会在前端持久化管理密码。实时 MQTT-over-WebSocket 遥测流使用独立的进程级随机 `dashboardToken`，管理密码绝不会通过 MQTT 或 WebSocket 监听器传输。
:::

### 通过 REST API 登录（`curl`）

在自动化脚本中，建议先换取 `Bearer` 令牌再调用管理接口：

```bash
export ADMIN_URL="http://127.0.0.1:18081"
export ADMIN_PASSWORD="<your-admin-password>"

TOKEN=$(curl -sf -X POST "$ADMIN_URL/api/v1/admin/login" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"admin\",\"password\":\"$ADMIN_PASSWORD\"}" \
  | jq -r '.token')

curl -sf "$ADMIN_URL/api/v2/status" \
  -H "Authorization: Bearer $TOKEN" | jq
```

脚本也支持直接传入 HTTP Basic（`-u "admin:$ADMIN_PASSWORD"`），但 Basic 认证失败同样会计入该 IP 的防爆破锁定阈值。

### 开启控制台 HTTPS

只要管理端口可被其他主机或负载均衡器访问，请立即启用 TLS（证书管理详见 [TLS 与负载均衡](./tls-and-load-balancing.md)）：

```yaml title="config/admin.yaml"
jmqx:
  admin:
    panel:
      host: 0.0.0.0
      port: 18081
      tls:
        enabled: true
        certChainFile: /etc/jmqx/certs/fullchain.pem
        privateKeyFile: /etc/jmqx/certs/privkey.pem
        privateKeyPassword: ""
```

## 2. 集中式集群总览配置 {#centralized-overview}

默认情况下（`jmqx.admin.enabled: false`），每个节点仅展示自身本地状态。如需在单个控制台中汇总整套 Core + Replicant 集群的客户端会话、节点指标与安全流水线统计，请指定一个接收节点（例如 `http://10.0.0.10:18081`），并让所有节点向该地址上报数据。

```yaml title="config/admin.yaml (reporter nodes)"
jmqx:
  admin:
    enabled: true
    url: http://10.0.0.10:18081
    clusterId: prod-iot
    nodeIp: "" # 可选固定上报 IP；留空则自动探测。
    http:
      connectTimeoutMs: 1500
      requestTimeoutMs: 3000
    metrics:
      intervalMs: 5000
    dashboard:
      publishIntervalMs: 2000
    panel:
      # /api/v1/internal/* 接口接受的共享密钥（请求头 X-Jmqx-Internal-Token）。
      # 留空禁用令牌鉴权；管理员凭据始终可用。
      internalToken: "${JMQX_ADMIN_INTERNAL_TOKEN}"
```

### 节点上报鉴权方式（`internalToken` vs 管理员凭据）

接收端 `/api/v1/internal/*` 内部上报接口同时支持**两种**恒定时间校验的鉴权方式：

1. **`X-Jmqx-Internal-Token` 请求头**：与 `jmqx.admin.panel.internalToken` 匹配。配置强随机共享密钥后，外部或自定义节点上报器无需持有超级管理员密码即可推送指标。
2. **HTTP Basic 管理员凭据**：内置 `HttpAdminReporter` 默认使用节点自身的 `adminAuthRuntime.current()` 用户名和密码发送 Basic 认证。

:::warning[关键配置避坑提示]
1. **认证/ACL 链路仅在首次启动时从 YAML 导入**：当 `data/admin-state-rocksdb` 尚不存在当前 `clusterId` 的安全配置时，JMQX 才会在 `AdminPanelServer` 初始化阶段导入 YAML 中的认证与授权配置。此后每次重启，均以 **`data/admin-state-rocksdb` 为权威数据源**——直接修改 YAML 将被忽略，必须通过管理控制台 / REST API 动态变更（详见 [认证体系](../features/authentication.md) 与 [授权 ACL](../features/authorization.md)），或先备份再重置状态目录。
2. **修改管理员密码会影响节点间上报**：由于内置 `HttpAdminReporter` 默认使用管理员凭据上报数据，若仅在中心接收节点修改了密码，其他仍持有旧密码的节点调用 `/api/v1/internal/nodes/<nodeId>/metrics` 时会收到 HTTP `401`。请同步更新各上报节点的凭据，或启用 `jmqx.admin.panel.internalToken` 并在内部上报调用中携带 `X-Jmqx-Internal-Token`。
:::

## 3. 控制台核心页面导览 {#console-walkthrough}

控制台各视图与交互式 **[REST API Explorer](/api)** 背后的 `/api/v1/*` 和 `/api/v2/*` 接口完全同源。

### 集群总览

集中展示活跃连接、持久化会话、集群成员、入/出站字节速率、认证/ACL 流水线计数以及 Core 与 Replicant 节点拓扑健康状态。

![JMQX Cluster Overview](/img/console/overview.png)

### SQL 规则引擎

支持在不重启 Broker 的前提下创建、编辑、测试、启停与删除 SQL 规则，变更会在集群内复制并持久化至 RocksDB。非法 SQL 会直接返回 HTTP `400`，不影响已运行规则——自定义输出目标请参阅 [SQL 规则引擎](../features/rule-engine.md) 与 [SPI 插件](../features/spi-plugins.md)。

![SQL Rule Engine](/img/console/rules.png)

### 实时日志追踪

无需调低全局日志级别，即可按 `clientid`、`topic`、`ip_address` 或 `username` 开启有界内存追踪，在线查看报文事件、按类型筛选并导出纯文本日志。完整 `/api/v2/traces` 自动化流程详见 [可观测性与实时追踪](./observability-and-tracing.md#live-tracing)。

![Live Log Tracing](/img/console/traces.png)

### 节点运维与优雅排水

查看 JVM 堆内存使用、活跃连接、排水状态与集群成员信息。在滚动重启或维护窗口前触发限速优雅排水，使 `/readyz` 立即切换为 `503`，并向 MQTT 5.0 客户端发送 `DISCONNECT 0x8B`（`Server Shutting Down`）。完整操作步骤见 [故障演练手册](./failure-drills.md#drill-4)。

![Node Operations and Graceful Drain](/img/console/node-ops.png)

## 4. 部署后验证清单 {#console-verification}

交付运维前，可执行以下命令验证控制台安全边界：

```bash
# 1. 验证健康探针可正常响应
curl -sf http://127.0.0.1:18081/healthz
curl -sf http://127.0.0.1:18081/readyz

# 2. 验证未认证 API 请求被拒绝（401）
curl -s -o /dev/null -w "%{http_code}\n" http://127.0.0.1:18081/api/v2/status

# 3. 验证超大请求体被拦截（413）
head -c 1100000 /dev/zero | curl -s -o /dev/null -w "%{http_code}\n" \
  -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  --data-binary @- http://127.0.0.1:18081/api/v2/rules
```

预期结果：`/healthz` 返回 `{"status":"UP"}`，`/readyz` 返回 `{"status":"READY"}`，未认证 `/api/v2/status` 返回 `401`，`1.1 MB` 请求体返回 `413`。

## 5. 生产加固建议 {#console-hardening}

- **原生启用 TLS 或通过内网反代卸载**：当运维人员需跨网段访问控制台时开启 `jmqx.admin.panel.tls.enabled: true`；若由本机 Sidecar 反向代理终止 TLS，则保持 `host: 127.0.0.1`。
- **隔离 `/metrics` 与管理接口**：允许监控命名空间抓取 `/metrics`，同时仅向运维 VPN 网段开放 `/admin/` 与 `/api/v1/*`。
- **按变更窗口统筹密码轮换**：轮换超级管理员密码会立即踢掉所有活跃的 `Bearer` 会话，请提前通知值班人员并同步更新各上报节点的凭据。
- **定期备份 `data/admin-state-rocksdb`**：该目录保存持久化管理密码、动态认证/ACL 链路、黑名单与集群配置，应与 Raft 元数据及规则存储一并纳入备份策略（详见 [配置参考手册](../best-practices/configuration-reference.md) 与 [Kubernetes 与 Helm 部署](./kubernetes-and-helm.md)）。
