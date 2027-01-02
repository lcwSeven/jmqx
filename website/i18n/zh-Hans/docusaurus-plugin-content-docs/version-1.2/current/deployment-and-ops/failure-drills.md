---
sidebar_position: 6
title: "集群故障演练与排障手册"
description: "4 套可直接执行的生产级故障演练 SOP（Leader 宕机、Core 追平、Replicant 分区、优雅排水），以及 15 项常见现象与 MQTT 错误码排查矩阵。"
---

建议在正式上线前以及重大基础设施升级后，在预发环境完整执行以下 4 套标准操作程序（SOP）。每项演练均列明前置条件、精确命令、预期日志/指标与通过标准。相关拓扑与监控配置详见 [多节点集群部署](./cluster-deployment.md)、[Kubernetes 与 Helm 部署](./kubernetes-and-helm.md) 及 [可观测性与实时追踪](./observability-and-tracing.md)。

## 1. 演练总览 {#drill-overview}

```mermaid
flowchart LR
  D1["演练 1: Core Leader 宕机 (electionTimeoutMs=1000ms)"] --> D2["演练 2: Core 离线重启 (Raft 快照加载)"]
  D2 --> D3["演练 3: Replicant 网络分区 (15s 清理阈值)"]
  D3 --> D4["演练 4: 优雅排水 (DISCONNECT 0x8B + /readyz 503)"]
```

执行演练前先导出常用环境变量：

```bash
export CORE1="10.0.0.11"
export CORE2="10.0.0.12"
export CORE3="10.0.0.13"
export REP1="10.0.0.21"
export ADMIN_PASSWORD="<your-admin-password>"
export TOKEN=$(curl -sf -X POST "http://$CORE1:18081/api/v1/admin/login" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"admin\",\"password\":\"$ADMIN_PASSWORD\"}" | jq -r '.token')
```

## 2. 4 套可执行故障演练 SOP {#drill-sops}

### 演练 1：Core Leader 宕机与 Multi-Raft 自动选主 {#drill-1}

**演练目标**：验证损失单个 Core 节点（含当前 Multi-Raft Leader）后，其余 Core 节点在 `electionTimeoutMs`（默认 `1000ms`）内自动完成选主，元数据写入不受中断。

**前置条件**：
- 健康的 3 Core（`core-1`、`core-2`、`core-3`）+ 2 Replicant（`replicant-1`、`replicant-2`）集群。
- `jmqx.cluster.raft.routeShards=4`、`jmqx.cluster.raft.sessionShards=4`、`jmqx.cluster.raft.electionTimeoutMs=1000`。
- Replicant 节点上有持续的 MQTT 发布/订阅测试流量。

**执行命令**：

```bash
# 1. 记录演练前的集群成员基线
curl -sf "http://$CORE1:18081/api/v2/cluster/members" \
  -H "Authorization: Bearer $TOKEN" | jq

# 2. 强制终止当前 Core Leader 进程（示例：core-1）
ssh ops@$CORE1 "sudo pkill -9 -f jmqx-app.jar"

# 3. 等待 3 秒后从存活 Core 节点查询成员状态
sleep 3
curl -sf "http://$CORE2:18081/api/v2/cluster/members" \
  -u "admin:$ADMIN_PASSWORD" | jq

# 4. 验证 Raft 写入依然能够正常提交
curl -sf -X POST "http://$CORE2:18081/api/v2/rules" \
  -u "admin:$ADMIN_PASSWORD" -H 'Content-Type: application/json' \
  -d '{
    "id": "drill-failover-check",
    "sql": "SELECT clientid, payload FROM \"drill/failover/#\"",
    "actions": [{"type": "log"}]
  }' | jq
```

**预期日志、指标与 API 输出**：
- 其余两个 Core 节点在约 `1000ms`（`electionTimeoutMs`）内完成全部分片组的 Multi-Raft 选举。
- 租约到期（`leaseTtlMs=15000ms`）后，`jmqx_cluster_members_active` 从 `5` 降至 `4`。
- `POST /api/v2/rules` 返回 HTTP `200`，新规则成功落盘。

**通过标准**：
- 无需人工干预即可自动选出新 Leader。
- 存活 Replicant 节点上的 MQTT 收发持续正常，无断连风暴。
- `core-2` 与 `core-3` 的 `GET /api/v2/rules` 均可查到 `drill-failover-check`。

---

### 演练 2：单 Core 离线重启与日志/快照追平 {#drill-2}

**演练目标**：验证重启后的 Core 节点能够自动重入 Multi-Raft 仲裁组，并通过日志回放或压缩快照完整追平离线期间新增的规则、保留消息与会话元数据。

**前置条件**：
- 已完成演练 1（`core-1` 处于停止状态，且 `core-2`/`core-3` 上已存在 `drill-failover-check` 规则与新保留消息）。

**执行命令**：

```bash
# 1. 重新启动 core-1（以 systemd 为例）
ssh ops@$CORE1 "sudo systemctl start jmqx"

# 2. 轮询就绪探针与集群成员直至恢复
until curl -sf "http://$CORE1:18081/readyz" | grep -q '"READY"'; do sleep 2; done
curl -sf "http://$CORE1:18081/api/v2/cluster/members" \
  -u "admin:$ADMIN_PASSWORD" | jq

# 3. 验证离线期间创建的规则已同步至 core-1
curl -sf "http://$CORE1:18081/api/v2/rules" \
  -u "admin:$ADMIN_PASSWORD" | jq '.rules[] | select(.id == "drill-failover-check")'

# 4. 查看 core-1 的 Raft 快照指标
curl -sf "http://$CORE1:18081/metrics" | grep '^jmqx_cluster_raft_snapshot_'

# 5. 清理演练规则
curl -sf -X DELETE "http://$CORE1:18081/api/v2/rules/drill-failover-check" \
  -u "admin:$ADMIN_PASSWORD" | jq
```

**预期日志、指标与 API 输出**：
- 启动日志输出 `[CLUSTER][CORE][MULTI-RAFT] started groups=...`；当跨过已截断日志边界时输出 `[CLUSTER][CORE][MULTI-RAFT] snapshot loaded group=...`。
- 若触发快照安装，`jmqx_cluster_raft_snapshot_load_success` 递增，`jmqx_cluster_raft_snapshot_entries` 反映已加载的状态条目数。
- `jmqx_cluster_members_active` 恢复为 `5`。

**通过标准**：
- `/readyz` 返回 `200 {"status":"READY"}`。
- `core-1` 上的 `drill-failover-check` 与 `core-2`/`core-3` 完全一致。
- 离线期间写入的保留消息与持久会话完整无损。

---

### 演练 3：Replicant 短时与长时网络分区（`< 15s` vs `> 15s`） {#drill-3}

**演练目标**：验证 `jmqx.cluster.nodeDownCleanupDelayMs`（默认 `15000ms`）阈值两侧的两条恢复路径：
- **短时分区（`< 15s`）**：自动重连并从上次确认位点增量无损回放，无需重建全局路由。
- **长时分区（`> 15s`）**：Core 延迟清理该 Replicant 的旧路由；网络恢复后 Replicant 通过全量路由快照重建视图。

**前置条件**：
- 活跃集群中 `replicant-1`（`10.0.0.21`）上有 MQTT 订阅端，`replicant-2` 上有发布端。
- 具备 `replicant-1` 上的 `sudo iptables` 权限（务必使用单行命令自动解除封禁）。

**执行命令**：

```bash
# 阶段 A：短时分区（5s < nodeDownCleanupDelayMs=15000）
ssh ops@$REP1 "sudo iptables -I OUTPUT -p tcp --dport 7800 -j DROP && sleep 5 && sudo iptables -D OUTPUT -p tcp --dport 7800 -j DROP"

# 观测恢复状态与跨节点转发指标
curl -sf "http://$REP1:18081/metrics" | grep -E '^jmqx_cluster_(members_active|forward_|frames_dropped)'

# 阶段 B：长时分区（20s > nodeDownCleanupDelayMs=15000）
ssh ops@$REP1 "sudo iptables -I OUTPUT -p tcp --dport 7800 -j DROP && sleep 20 && sudo iptables -D OUTPUT -p tcp --dport 7800 -j DROP"

# 等待成员心跳与快照重建完成，验证订阅端恢复收信
sleep 10
curl -sf "http://$CORE1:18081/api/v2/cluster/members" \
  -u "admin:$ADMIN_PASSWORD" | jq
```

**预期日志、指标与 API 输出**：
- **阶段 A（5s）**：`replicant-1` 在 `reconnectBackoffMs`（`1000ms`）后自动重连，并从 Core 回放缓冲（`replay.maxEvents=200000`）增量追平。`jmqx_cluster_members_active` 保持稳定，全局路由**不会**被拆除。
- **阶段 B（20s）**：超过 `15000ms` 后 Core 清理 `replicant-1` 的失效路由，`jmqx_cluster_members_active` 减少 `1`；`7800` 恢复后 `replicant-1` 重新注册并执行全量路由快照重建。

**通过标准**：
- 两个阶段均无永久性路由丢失。
- 阶段 B 恢复后，`replicant-2` 发布的跨节点消息重新送达 `replicant-1` 订阅端，`jmqx_cluster_members_active` 回到 `5`。
- 确认 `iptables` 规则已清理（`sudo iptables -L OUTPUT -n | grep 7800` 输出为空）。

---

### 演练 4：优雅排水无损迁移 {#drill-4}

**演练目标**：验证发起优雅排水后，`/readyz` 立即切换为 `503`、Broker 拒绝新 `CONNECT`、以设定速率向 MQTT 5.0 客户端下发 `DISCONNECT 0x8B`（`Server Shutting Down`），将连接平滑迁往健康节点而无重连风暴。

**前置条件**：
- 负载均衡或 Kubernetes Service 后端挂载多台 Replicant 节点。
- 压测工具维持 5,000 条 MQTT 5.0 在线连接。

**执行命令**：

```bash
# 1. 以 500 会话/秒发起优雅排水（默认 500，合法范围 10..50000）
curl -sf -X POST "http://$REP1:18081/api/v2/node/drain" \
  -u "admin:$ADMIN_PASSWORD" -H 'Content-Type: application/json' \
  -d '{"ratePerSecond": 500}' | jq

# 2. 立即验证 /readyz 返回 HTTP 503 DRAINING
curl -i -s "http://$REP1:18081/readyz"

# 3. 持续观察排水进度直至 remainingSessions 归零
watch -n 1 "curl -sf http://$REP1:18081/api/v2/node/drain -u 'admin:$ADMIN_PASSWORD' | jq"

# 4. 验证 Prometheus 排水指标置为 1
curl -sf "http://$REP1:18081/metrics" | grep '^jmqx_node_draining'
```

**预期日志、指标与 API 输出**：
- `GracefulDrainController` 输出日志：
  - `[DRAIN] started draining sessions=5000, ratePerSecond=500`
  - `[DRAIN] completed disconnecting 5000 sessions`
- `GET /readyz` 立即返回：
  ```text
  HTTP/1.1 503 Service Unavailable
  {"status":"DRAINING","remainingSessions":<n>}
  ```
- `jmqx_node_draining` 变为 `1`。
- MQTT 5.0 客户端收到原因码为 `0x8B`（`Server Shutting Down`）的 `DISCONNECT` 报文，并平滑重连至其他健康节点。

**通过标准**：
- 负载均衡在大规模断连前已将 `replicant-1` 摘除。
- `remainingSessions` 在约 `10s`（`5000 / 500`）内平稳降至 `0`，集群总连接数 `sum(jmqx_connections_active)` 恢复至 `5000` 且无持续错误飙升。
- `jmqx_broker_inflight_abandoned_after_retries` 无异常增长。

## 3. 现象与错误码排查矩阵（15 项） {#troubleshooting-matrix}

| # | 现象 / 错误码 | 根因 | 处理方案 |
| --- | --- | --- | --- |
| 1 | `Unable to make field ... ArrayList.elementData accessible` | 缺少反射/序列化所需的 JVM 模块开放参数。 | 在启动命令中添加 `--add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED`。 |
| 2 | `LOCK: No locks available`（RocksDB） | 多个 JMQX 进程同时打开同一数据目录，或将目录挂载在不支持文件锁的 NFS 上。 | 为每个节点分配独立本地目录或独立 Kubernetes PVC（`ReadWriteOnce`），禁止多 Pod 共享同一 RocksDB 目录。 |
| 3 | `Too many open files` | 高并发连接下操作系统文件描述符上限（`ulimit -n`）耗尽。 | 调大 `nofile`（systemd 中设置 `LimitNOFILE=1048576`，容器运行时同步调高），并核查宿主机 `fs.file-max`。 |
| 4 | 管理 API 返回 HTTP `429`（`too many failed login attempts`） | `LoginThrottle` 在 `60s` 内检测到同一 IP 失败 `5` 次触发锁定（Basic 认证与改密失败同样计入）。 | 按响应头 `Retry-After` 退避等待（初始 `30s`，翻倍至最高 `600s`），并修正脚本或浏览器中的错误密码；一次成功登录会清除锁定记录。 |
| 5 | 集中式控制台停止更新，节点日志报 `/api/v1/internal/*` HTTP `401` | 中心接收节点修改了管理员密码，而其他上报节点仍使用旧的 Basic 凭据上报。 | 同步更新各上报节点凭据，或配置 `jmqx.admin.panel.internalToken` 并在内部上报调用中使用 `X-Jmqx-Internal-Token`。 |
| 6 | 重启后认证或 ACL YAML 修改不生效 | `data/admin-state-rocksdb` 已存在，YAML 安全配置仅在**首次启动**时导入。 | 通过 [管理控制台](./admin-console.md) 或 `/api/v1/*` API 动态更新；若需重新从 YAML 初始化，请先备份并清空 `data/admin-state-rocksdb`。 |
| 7 | 用户名密码正确但返回 `CONNACK 0x87`（`Not Authorized`） | 客户端声明的遗嘱（Will）主题未通过 `PUBLISH` ACL 校验，或账号被安全策略拒绝。 | 检查 `jmqx_security_acl_deny` 与 [授权 ACL](../features/authorization.md)，确保客户端同时拥有业务主题与 Will 主题的 `PUBLISH` 权限。 |
| 8 | `SUBACK 0x8F`（`Topic Filter Invalid`）或 `0x9E`（`Shared Subscriptions Not Supported`） | `0x8F`：主题过滤器格式非法（如通配符位置错误或 `$share` 组名为空）。`0x9E`：服务端禁用或不支持共享订阅。 | 校验主题语法（如 `$share/{group}/{filter}`），确认服务端配置已启用共享订阅，并借助 `/api/v2/traces` 抓包排查。 |
| 9 | `DISCONNECT 0x82`（`Protocol Error`）或 `0x8E`（`Session Taken Over`） | `0x82`：客户端发送了畸形报文或违反 MQTT 5.0 协议约束。`0x8E`：另一连接使用相同 `clientId` 完成了登录踢线。 | `0x82` 可通过 `/api/v2/traces` 检查报文属性与客户端 SDK 版本；`0x8E` 请确保每台设备使用全局唯一的 `clientId`。 |
| 10 | 不确定 Linux 是否已启用 `io_uring` 或 `epoll` | `NettyTransportSupport` 按 `io_uring` → `epoll` → `kqueue` → `nio` 自动探测，缺乏原生库或内核支持时会回退至 `nio`。 | 检查启动日志中的传输模式探测输出，或显式传入 `-Djmqx.transport.type=io_uring` / `-Djmqx.transport.type=epoll` 验证（若回退 `NIO` 需核查内核版本与原生依赖）。 |
| 11 | 共享订阅消费者收不到消息 | 语法错误、主题不匹配、缺少 ACL 权限、连接不可写或 Raft 分片无 Leader。 | 依次排查：① `$share/{group}/{filter}` 格式；② 主题是否匹配；③ ACL 是否放行订阅与发布；④ 消费者 Socket 健康度；⑤ Core 仲裁组已选出 Leader。 |
| 12 | Core 节点无法组成仲裁组（`raft.serverId=0.0.0.0:17800`） | `jmqx.cluster.raft.serverId` 误配为通配地址 `0.0.0.0`，对端无法拨号建立 Raft RPC。 | 改为其他 Core 可达的真实 IP 或 Headless DNS 域名（如 `10.0.0.11:17800` 或 `jmqx-core-0.jmqx-core-headless:17800`）。 |
| 13 | Docker 容器因数据/日志目录 `Permission denied` 崩溃 | 宿主机挂载目录属主为 `root`，而容器以非特权 UID `1000` 运行。 | 执行 `sudo chown -R 1000:1000 /path/to/jmqx-data` 修正权限，或在 Kubernetes 清单中设置 `securityContext.fsGroup: 1000`。 |
| 14 | `POST /api/v2/rules` 返回 HTTP `400`（`invalid sql`） | `RuleSqlParser` 拒绝了非法 SQL（例如缺少 `FROM "topicFilter"` 或含 `/` 的主题未加双引号）。 | 根据响应体 `message` 修正 SQL 表达式；运行中的已有规则不受影响。详见 [SQL 规则引擎](../features/rule-engine.md)。 |
| 15 | QoS 0 消息被静默丢弃（`jmqx_broker_publish_dropped_not_writable` 上升） | 慢消费者 Socket 写缓冲区已满，Broker 主动丢弃 QoS 0 帧以保护堆内存与健康节点。 | 结合连接指标与 `/api/v2/traces` 定位慢消费者，扩容消费端或使用共享订阅分流，或将关键数据升级为 QoS 1 并配置合理会话过期时间。 |
