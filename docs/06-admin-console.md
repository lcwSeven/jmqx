# 管理页面（Admin Console）

## 1. 目标与定位

JMQX 管理页面是 `jmqx-app` 的内嵌控制台，目标是提供：

- Broker 运行态可观测（连接、流量、客户端状态）
- 安全策略可配置（ACL / AUTH）
- 安全与桥接配置动态生效（降低重启频率）

该管理页面默认与 Broker 同进程启动，适合单机与中小规模集群运维场景。

## 2. 启动与访问

默认配置（`config/admin.yaml`）：

- `jmqx.admin.panel.enabled=true`
- `jmqx.admin.panel.host=127.0.0.1`（只监听本机回环）
- `jmqx.admin.panel.port=18081`
- `jmqx.admin.panel.basePath=/admin`

访问地址：

- `http://127.0.0.1:18081/admin/`

> 首次启动时，若未显式配置口令（或配置的仍是出厂值 `public`），broker 会生成随机管理员密码并以 WARN 级别
> 在启动日志中打印一次，之后固化到本地存储；需要固定口令请设置 `-Djmqx.admin.auth.password`。
> 管理端口默认不提供 TLS：设置 `jmqx.admin.panel.tls.enabled=true` 并给出 `tls.certChainFile` / `tls.privateKeyFile`（PEM，私钥为 PKCS#8）即可改为 HTTPS。需要从其他机器访问时，显式设置
> `jmqx.admin.panel.host=0.0.0.0`（Docker 镜像与 Kubernetes 清单已这样设置），开启 TLS，并用网络策略或反向代理把 18081 限制在可信网络内。Kubernetes 清单默认只通过 LoadBalancer 暴露 MQTT 端口，
> 控制台请用 `kubectl port-forward` 访问。

### 2.1 登录与会话

- 页面登录把用户名/口令 `POST /api/v1/admin/login` 换成一个随机会话 token（只保存在浏览器 sessionStorage，口令不落浏览器），之后所有 API 请求携带 `Authorization: Bearer <token>`；`POST /api/v1/admin/logout` 注销。
- token 仅存在于进程内存：空闲超过 `jmqx.admin.panel.session.idleTimeoutSeconds`（默认 30 分钟）或自登录起超过 `absoluteTimeoutSeconds`（默认 12 小时）即失效；修改管理员口令会让**全部** token 失效，重启亦然。
- 同一来源地址在 `login.windowSeconds` 内登录失败达到 `login.maxFailures`（默认 5）次后被锁定，锁定期间返回 HTTP 429 并带 `Retry-After`（30 秒起，每再失败一次翻倍，上限 `login.maxLockSeconds`）。用 HTTP Basic 猜口令同样计入。
- 脚本和节点上报仍可直接使用 HTTP Basic（`-u admin:密码`）。
- 安全兜底：非 GET 的 API 请求必须是 JSON 请求体且同源（校验 `Origin` / `Sec-Fetch-Site` / `Content-Type`），跨站表单提交返回 403；请求体超过 `jmqx.admin.panel.maxRequestBodyBytes` 返回 413；静态资源路径中的 `..` 一律拒绝。

## 3. 架构说明

管理页面采用“静态前端 + 内嵌 HTTP API + Broker 运行时对象直连”的模式：

1. 前端静态资源由 `AdminPanelServer` 直接托管
2. 页面通过 `/api/v1/*` 访问管理 API
3. API 读取 Broker 运行时对象（会话、订阅、连接指标）
4. 页面通过 MQTT over WebSocket 订阅 `$SYS/dashboard/...` 获取实时更新

关键组件：

- `jmqx-app/src/main/java/com/jmqx/admin/embedded/AdminPanelServer.java`
- `jmqx-app/src/main/java/com/jmqx/admin/embedded/EmbeddedAdminStateStore.java`
- `jmqx-core/src/main/java/com/jmqx/broker/MqttBrokerMessageHandler.java`

集群统一概览前提：

- 需要在各节点开启 `jmqx.admin.enabled=true`
- 需要让各节点的 `jmqx.admin.url` 指向同一个管理端，例如 `http://10.0.0.10:18081`
- 需要让同一集群内节点使用相同的 `jmqx.admin.clusterId`
- 管理端会通过 `/api/v1/internal/nodes/{nodeId}/metrics` 聚合各节点指标，再由 `/api/v1/cluster/overview` 对外返回

## 4. 功能清单

### 4.1 集群概览

- 展示连接总数、入/出流量、节点列表、节点角色
- 支持接口拉取 + MQTT 实时推送双路径更新

### 4.2 客户端列表/详情

- 列表字段：客户端 ID、节点、IP、Keepalive、连接方式、用户名、上线时间
- 支持按 `clientId`、`userName` 搜索
- 支持查看客户端订阅主题详情

### 4.3 安全配置

- ACL 配置页
- 连接鉴权配置页（向导式创建）
- 插件链、缓存时间、启用状态可配置
- 鉴权链/ACL 链只在**首次启动**（管理状态库为空）时从本地配置（如 `jmqx.auth.chain`）导入，之后以管理状态库中保存的配置为准并同步到各节点。因此修改 `-Djmqx.auth.chain` / YAML 对已有数据目录不生效，请在控制台「连接鉴权配置页」修改，或换一个新的数据目录

### 4.4 SQL 规则引擎（v1.2）

- 可视化创建、编辑、启停与删除 SQL 规则，实时展示 `evaluated / matched / failed` 与各 Sink 的 `delivered / dropped / deadLetter` 指标
- 支持 `republish`、`webhook`、`kafka`、`jdbc`、`log` 以及通过 `jmqx-spi` 注册的自定义 Sink

### 4.5 实时日志追踪（Log Tracing，v1.2）

- 支持按 `clientid`、`topic` 或 `ip` 创建临时追踪规则，设置持续时间与载荷格式（`text` / `hex`）
- 在线检索、按事件类型过滤、停止、清空并删除追踪日志，便于定位客户端接入与投递异常

### 4.6 节点运维与优雅排水（Node Ops，v1.2）

- 实时查看当前节点角色、JDK 版本、连接/会话数、堆内存使用与活跃集群成员租约列表
- 提供带确认弹窗的优雅排水面板，按指定速率（`ratePerSecond`）平滑迁移 MQTT 5.0 连接

## 5. 接口总览（`/api/v1` 与 `/api/v2`）

完整 REST API v2 契约见 [docs/openapi.yaml](openapi.yaml)（OpenAPI 3.0.3，已由 `OpenApiSpecContractTest` 自动校验）。

### 5.1 控制面 v1（`/api/v1`）

| 接口 | 方法 | 用途 |
|---|---|---|
| `/admin/login` | POST | 用 `{username, password}` 换取会话 token（`{token, username, role, expiresAt}`） |
| `/admin/logout` | POST | 注销当前 Bearer token |
| `/admin/session` | GET | 当前会话信息（含 `expiresAt` 与面板实时连接用的 `dashboardToken`） |
| `/admin/password` | PUT | 修改管理员口令（使所有会话 token 失效） |
| `/clusters` | GET | 查询集群列表 |
| `/cluster/overview` | GET | 查询概览 |
| `/clients` | GET | 查询客户端列表 |
| `/clients/{clientId}` | GET | 查询客户端详情 |
| `/security/config` | GET/PUT | 查询/更新 ACL 与 AUTH 配置 |
| `/cluster/config` | GET/PUT | 查询/保存集群部署配置 |
| `/cluster/full-config` | GET | 查询完整配置 |

### 5.2 运维与规则 v2（`/api/v2`）

| 接口 | 方法 | 用途 |
|---|---|---|
| `/api/v2/status` | GET | 当前节点状态、JDK 版本、连接/会话、堆内存、排水状态与规则/追踪计数 |
| `/api/v2/cluster/members` | GET | 活跃集群成员租约列表 |
| `/api/v2/rules` | GET / POST | 查询全部 SQL 规则指标 / 校验并创建或更新规则（集群同步） |
| `/api/v2/rules/{id}` | DELETE | 删除指定规则并释放 Sink 资源 |
| `/api/v2/node/drain` | GET / POST | 查询排水进度 / 启动限速优雅排水 |
| `/api/v2/traces` | GET / POST | 查询全部追踪规则 / 创建日志追踪规则（`clientid` / `topic` / `ip`） |
| `/api/v2/traces/{name}` | GET / DELETE | 获取追踪规则摘要 / 删除追踪规则 |
| `/api/v2/traces/{name}/logs` | GET | 检索追踪日志（支持 `search`、`event`、`limit` 参数） |
| `/api/v2/traces/{name}/stop` | POST / PUT | 停止指定追踪规则 |
| `/api/v2/traces/{name}/clear` | POST | 清空指定追踪规则缓存日志 |

## 6. 数据打通与生效范围

### 6.1 读链路（已打通）

- `/cluster/overview` 读取管理端已聚合的节点指标；若远端节点尚未上报，则至少包含当前节点快照
- `/clients*` 读取 `SessionRegistry` 与 `SubscriptionRegistry`
- 页面实时流订阅：
  - `$SYS/dashboard/{clusterId}/cluster/overview`
  - `$SYS/dashboard/{clusterId}/client/connected`
  - `$SYS/dashboard/{clusterId}/client/disconnected`

### 6.1.1 集群指标上报链路

- Broker 节点通过 `HttpAdminReporter` 周期性上报节点指标
- 上报地址由 `jmqx.admin.url` 决定
- 建议将所有节点统一上报到承载管理页的节点 `http://<admin-host>:18081`

### 6.2 写链路（已动态生效）

- `PUT /security/config`
  - 动态重载 `ReloadableAuthProvider`
  - 动态重载 `ReloadableAclAuthorizer`
- `PUT /bridge/config`
  - 动态重载桥接器配置

### 6.3 集群配置（当前仅管理态保存）

- `sharedSubscriptionMaxMembersPerGroup`
- `coreNodes`
- `replicantNodes`
- `coreAcceptClientConnections`

以上字段只用于保存部署期望值，不会在运行中热更新；变更后需要重启或重部署节点才会生效。

## 7. 运维建议

1. 生产环境建议将管理页面监听在内网地址，并结合网关做访问控制。
2. 对 `security/config` 变更建立审计（谁在何时修改了插件链与缓存时间）。
3. 将 `$SYS/dashboard` 主题纳入监控采集，便于定位页面与 Broker 数据差异。
4. 将集群配置视为部署配置，不要在运行中修改后直接假设已生效。

## 8. 常见排障

### 8.1 页面打不开

检查：

- `jmqx.admin.panel.enabled=true`
- `jmqx.admin.panel.port` 未被占用
- 访问路径是否为 `/admin/`（注意末尾斜杠）

### 8.2 页面实时数据不更新

检查：

- Broker WS 端口与路径：`jmqx.broker.websocket.port`、`jmqx.broker.websocket.path`
- 页面是否可连 `ws://<broker-host>:<ws-port>/mqtt`
- `$SYS/dashboard/{clusterId}/...` 主题是否有数据

### 8.3 配置保存后未生效

检查：

- 是否属于“当前仅管理态保存”的集群配置字段
- AUTH/ACL 插件链配置是否合法（插件名、地址、凭据）
- 日志中是否出现插件初始化异常
