---
sidebar_position: 5
title: "可观测性、Prometheus 指标与实时追踪"
description: "完整的 Prometheus /metrics 指标字典（全部 28 个 jmqx_* 指标及 JVM/ZGC）、12 面板 Grafana 仪表盘、Alertmanager 告警规则与实时日志追踪指南。"
---

每个 JMQX 节点默认在管理端口 `18081` 暴露健康探针、基于 Micrometer 的 Prometheus 指标端点以及有界内存实时日志追踪 API。如需在线查看和调试各 REST 接口定义，请打开交互式 **[REST API Explorer](/api)**。

## 1. 探针与可观测性架构 {#obs-architecture}

| 端点 | 正常响应 | 未就绪 / 异常 | 用途 |
| --- | --- | --- | --- |
| `GET /healthz` | `200 {"status":"UP"}` | 进程不可达 | Kubernetes `livenessProbe`，只要 HTTP 服务可响应即返回成功。 |
| `GET /readyz` | `200 {"status":"READY"}` | `503 STARTING` / `503 DRAINING` | Kubernetes `readinessProbe`，优雅排水期间会同时返回 `remainingSessions`。 |
| `GET /metrics` | `200 text/plain; version=0.0.4` | `503 metrics unavailable` | Prometheus 抓取端点，暴露全部 `jmqx_*` 指标与 JVM/ZGC 指标。 |
| `/api/v2/traces/*` | `200 application/json` | `400` / `404` / `503` | 有界实时报文/事件追踪接口，需使用控制台 `Bearer` 令牌或 HTTP Basic 鉴权。 |

```mermaid
flowchart LR
  Core["Core 节点 (:18081/metrics)"] --> Prom["Prometheus / ServiceMonitor (15s)"]
  Rep["Replicant 节点 (:18081/metrics)"] --> Prom
  Prom --> Graf["Grafana (JMQX Cluster Overview, 12 面板)"]
  Prom --> Alert["Alertmanager 告警规则"]
  Ops["SRE / 控制台"] -->|"Bearer 令牌"| Trace["/api/v2/traces (内存环形缓冲)"]
```

`BrokerMetricsRegistry` 导出的所有指标均自动附带以下两个公共标签：

- `node`：取值自 `jmqx.node.id`（为空时默认 `node-1`）。
- `role`：节点角色（`CORE` 或 `REPLICANT`，为空时默认 `CORE`）。

### Kubernetes ServiceMonitor 与静态抓取配置

仓库在 `deploy/monitoring/prometheus-servicemonitor.yaml` 中提供了开箱即用的 `ServiceMonitor` 与静态 `prometheus.yml` 示例：

```yaml title="deploy/monitoring/prometheus-servicemonitor.yaml"
apiVersion: monitoring.coreos.com/v1
kind: ServiceMonitor
metadata:
  name: jmqx
  labels:
    app.kubernetes.io/name: jmqx
spec:
  selector:
    matchLabels:
      app.kubernetes.io/name: jmqx
  endpoints:
    - port: admin
      path: /metrics
      interval: 15s
      scrapeTimeout: 10s
```

独立物理机/虚拟机部署示例：

```yaml title="prometheus.yml"
scrape_configs:
  - job_name: jmqx
    metrics_path: /metrics
    scrape_interval: 15s
    static_configs:
      - targets:
          - 10.0.0.11:18081
          - 10.0.0.12:18081
          - 10.0.0.13:18081
          - 10.0.0.21:18081
```

## 2. 完整 Prometheus `/metrics` 指标字典 {#metrics-reference}

`BrokerMetricsRegistry` 共注册了 **28** 个 `jmqx_*` 指标（由 Micrometer 以 Prometheus snake_case 格式输出），并绑定了标准 JVM 与系统指标。

### 连接、会话、流量与持久化存储

| 指标名（Prometheus） | 来源与含义 | 告警 / 解读建议 |
| --- | --- | --- |
| `jmqx_connections_active` | 当前节点活跃的 TCP/MQTTS/WS/WSS 连接数 | 跨节点 `sum(...)` 得到集群总并发连接。 |
| `jmqx_sessions_active` | 当前活跃 MQTT 会话数（在线 + 离线持久会话） | 与 `jmqx_connections_active` 对比可识别离线会话堆积。 |
| `jmqx_bytes_inbound` | 累计入站字节数 | 建议使用 `rate(jmqx_bytes_inbound[1m])` 观测吞吐。 |
| `jmqx_bytes_outbound` | 累计出站字节数 | 建议使用 `rate(jmqx_bytes_outbound[1m])` 观测吞吐。 |
| `jmqx_storage_rocksdb_write_failures` | Broker 捕获并存活下来的 RocksDB 写入失败累计次数 | **严重**：任何大于 0 的增长均意味着已确认数据可能未落盘。 |

### 保留消息存储（Retained）

| 指标名（Prometheus） | 来源与含义 | 告警 / 解读建议 |
| --- | --- | --- |
| `jmqx_retained_entries` | 当前保留消息条目数 | 副本集群通常使用 `max(...)`，单节点排障按 `node` 查看。 |
| `jmqx_retained_bytes` | 保留消息占用总字节数 | 对照容量上限评估剩余水位。 |
| `jmqx_retained_evicted` | 累计被淘汰的保留消息数 | 上升说明触发了容量上限或淘汰压力。 |
| `jmqx_retained_rejected_too_large` | 因载荷超过大小限制而被拒绝的保留消息累计数 | 检查发布端载荷大小与 Broker 限制配置。 |
| `jmqx_retained_rejected_capacity` | 因存储已满而被拒绝的保留消息累计数 | 需扩容存储或清理过期保留主题。 |

### 安全流水线（认证与 ACL）

| 指标名（Prometheus） | 来源与含义 | 告警 / 解读建议 |
| --- | --- | --- |
| `jmqx_security_auth_success` | `CONNECT` 认证成功累计数 | 使用 `rate(...[1m])` 观测连接认证速率。 |
| `jmqx_security_auth_failure` | `CONNECT` 认证失败累计数（凭据无效） | 突增通常意味着设备配置错误或遭受撞库攻击。 |
| `jmqx_security_auth_error` | 认证后端异常累计数（超时、服务不可用等） | **立即告警**：外部认证源（HTTP/DB/JWT）出现故障。 |
| `jmqx_security_acl_allow` | `PUBLISH` ACL 放行累计数 | 使用 `rate(...[1m])` 观测授权吞吐量。 |
| `jmqx_security_acl_deny` | `PUBLISH` ACL 拒绝累计数 | 突增需结合近期主题策略变更排查（详见 [授权 ACL](../features/authorization.md)）。 |

### 集群状态、规则引擎与节点排水

| 指标名（Prometheus） | 来源与含义 | 告警 / 解读建议 |
| --- | --- | --- |
| `jmqx_cluster_members_active` | `ClusterMembershipRegistry` 统计的活跃集群成员数 | 低于预期 `Core + Replicant` 数量表示存在掉线或网络分区。 |
| `jmqx_rules_count` | 当前节点已注册 SQL 规则数 | 规则变更后核对各节点数量是否一致。 |
| `jmqx_node_draining` | 优雅排水激活时为 `1`，否则为 `0` | 与 `/readyz` 返回 `503 DRAINING` 状态同步。 |

### 投递丢弃计数（Delivery Loss）

| 指标名（Prometheus） | 来源与含义 | 告警 / 解读建议 |
| --- | --- | --- |
| `jmqx_broker_publish_dropped_not_writable` | 因订阅者 Socket 写缓冲已满而丢弃的 QoS 0 消息数 | 提示存在慢消费者或发送缓冲区偏小。 |
| `jmqx_broker_inflight_abandoned_after_retries` | QoS 1/2 消息在耗尽重试次数后被放弃的累计数 | **高优先级**：可靠消息已无法投递至卡死/长期离线客户端。 |
| `jmqx_cluster_frames_dropped_slow_peer` | 对端节点持续未消费而丢弃的集群帧数 | 表明跨节点链路拥塞或对端 JVM 停顿。 |

### 跨节点转发队列

| 指标名（Prometheus） | 来源与含义 | 告警 / 解读建议 |
| --- | --- | --- |
| `jmqx_cluster_forward_dispatched` | 跨节点异步分发成功的转发帧累计数 | 用 `rate(...[1m])` 监控 `7900` 端口扇出速率。 |
| `jmqx_cluster_forward_dropped` | 跨节点转发队列丢弃的帧累计数 | 非零增长说明异步转发队列溢出或入队超时。 |
| `jmqx_cluster_forward_queue_size` | 跨节点转发队列当前积压深度 | 持续走高是 `jmqx_cluster_forward_dropped` 的前兆。 |

### Multi-Raft 快照指标

| 指标名（Prometheus） | 来源与含义 | 告警 / 解读建议 |
| --- | --- | --- |
| `jmqx_cluster_raft_snapshot_save_success` | Raft 快照保存成功累计数 | 确认周期性日志压缩正常执行。 |
| `jmqx_cluster_raft_snapshot_save_failure` | Raft 快照保存失败累计数 | **警告**：排查 `data/raft-metadata` 磁盘空间、IOPS 与目录权限。 |
| `jmqx_cluster_raft_snapshot_load_success` | Raft 快照加载成功累计数 | Core 节点离线重启并通过快照追平时递增。 |
| `jmqx_cluster_raft_snapshot_entries` | 最近一次快照包含的状态条目数 | 用于跟踪元数据规模变化趋势。 |

### JVM、分代 ZGC 与系统指标

`BrokerMetricsRegistry` 同时绑定了五组标准 Micrometer 指标集：

- `ClassLoaderMetrics`（`jvm_classes_loaded_classes` 等）
- `JvmMemoryMetrics`（`jvm_memory_used_bytes{area="heap"}`、`jvm_memory_max_bytes` 等）
- `JvmGcMetrics`（`jvm_gc_pause_seconds_max`、`jvm_gc_pause_seconds_count`、`jvm_gc_memory_allocated_bytes_total`）——直接反映 **Generational ZGC** 停顿时间
- `ProcessorMetrics`（`system_cpu_usage`、`process_cpu_usage`）
- `JvmThreadMetrics`（`jvm_threads_live_threads`、`jvm_threads_states_threads`）

## 3. 预置 Grafana 仪表盘（12 个面板） {#grafana-dashboard}

在 Grafana 中通过 **Dashboards → Import → Upload JSON** 导入仓库文件 `deploy/monitoring/grafana-dashboard.json`。仪表盘 UID 为 `jmqx-overview`，标题为 **`JMQX Cluster Overview`**，默认刷新周期 `10s`，时间范围 `now-1h`。

| # | 面板标题 | 类型 | PromQL 查询 |
| --- | --- | --- | --- |
| 1 | Active Connections | `stat` | `sum(jmqx_connections_active)` |
| 2 | Active Sessions | `stat` | `sum(jmqx_sessions_active)` |
| 3 | Active Cluster Members | `stat` | `max(jmqx_cluster_members_active)` |
| 4 | SQL Rules Count | `stat` | `max(jmqx_rules_count)` |
| 5 | Draining Nodes | `stat` | `sum(jmqx_node_draining)` |
| 6 | Retained Entries | `stat` | `max(jmqx_retained_entries)` |
| 7 | Inbound & Outbound Bytes/s | `timeseries` | `rate(jmqx_bytes_inbound[1m])` / `rate(jmqx_bytes_outbound[1m])` |
| 8 | Retained Storage Bytes & Evicted | `timeseries` | `jmqx_retained_bytes` / `jmqx_retained_evicted` |
| 9 | Auth Rate (success / failure / error) | `timeseries` | `rate(jmqx_security_auth_success[1m])` / `rate(jmqx_security_auth_failure[1m])` / `rate(jmqx_security_auth_error[1m])` |
| 10 | ACL Rate (allow / deny) | `timeseries` | `rate(jmqx_security_acl_allow[1m])` / `rate(jmqx_security_acl_deny[1m])` |
| 11 | JVM Heap Used Bytes | `timeseries` | `sum by (node) (jvm_memory_used_bytes{area="heap"})` |
| 12 | JVM GC Max Pause (seconds) | `timeseries` | `jvm_gc_pause_seconds_max` |

## 4. 生产级 Alertmanager PromQL 告警规则 {#alertmanager-rules}

将以下基础告警规则加载至 Prometheus，并根据实际集群规模调整阈值（如预期成员数 `5`）：

```yaml title="jmqx-alerts.yaml"
groups:
  - name: jmqx.rules
    rules:
      - alert: JmqxRocksDbWriteFailures
        expr: increase(jmqx_storage_rocksdb_write_failures[5m]) > 0
        for: 0m
        labels:
          severity: critical
        annotations:
          summary: "RocksDB write failures detected on {{ $labels.node }}"
          description: "Acknowledged broker data may not be persisted. Check disk health, space, and permissions immediately."

      - alert: JmqxHighGcPause
        expr: jvm_gc_pause_seconds_max > 0.25
        for: 2m
        labels:
          severity: warning
        annotations:
          summary: "High GC pause on {{ $labels.node }} ({{ $value }}s)"
          description: "Verify -XX:+UseZGC is active and heap headroom is adequate."

      - alert: JmqxAuthErrorSpike
        expr: rate(jmqx_security_auth_error[5m]) > 1
        for: 2m
        labels:
          severity: critical
        annotations:
          summary: "Authentication backend errors spiking on {{ $labels.node }}"
          description: "External auth provider is returning runtime errors (timeouts or 5xx)."

      - alert: JmqxClusterMemberDown
        expr: max(jmqx_cluster_members_active) < 5
        for: 1m
        labels:
          severity: critical
        annotations:
          summary: "Active cluster members below expected quorum/size (current={{ $value }})"
          description: "Check /api/v2/cluster/members and node heartbeat logs."

      - alert: JmqxRetainedEvictionActive
        expr: increase(jmqx_retained_evicted[5m]) > 0 or increase(jmqx_retained_rejected_capacity[5m]) > 0
        for: 2m
        labels:
          severity: warning
        annotations:
          summary: "Retained message eviction or capacity rejection on {{ $labels.node }}"
          description: "Review retained store sizing and topic TTL policies."

      - alert: JmqxInflightAbandoned
        expr: increase(jmqx_broker_inflight_abandoned_after_retries[5m]) > 0
        for: 1m
        labels:
          severity: warning
        annotations:
          summary: "QoS 1/2 inflight messages abandoned on {{ $labels.node }}"
          description: "Reliable deliveries exhausted retries. Inspect slow or persistently offline subscribers."
```

:::tip[补充传输层告警]
大规模集群建议同时监控 `increase(jmqx_cluster_forward_dropped[5m]) > 0`、`increase(jmqx_cluster_frames_dropped_slow_peer[5m]) > 0` 以及 `increase(jmqx_cluster_raft_snapshot_save_failure[10m]) > 0`。
:::

## 5. 实时日志追踪（`/api/v2/traces`） {#live-tracing}

在线排查单个异常设备或主题时，切勿直接放开全局 `DEBUG` 日志。可使用有界内存追踪 API（每条规则默认缓存 `DEFAULT_MAX_ENTRIES = 2000` 条记录，载荷预览上限 `512` 字节；`durationMinutes` 默认 `30` 分钟，上限 `10080` 分钟 / 7 天）。

支持的 `type` 过滤维度（`TraceFilterType`）：

- `clientid`：精确匹配 MQTT 客户端 ID（`<clientId>`）
- `topic`：MQTT 主题过滤器（支持 `+` 与 `#` 通配符）
- `ip_address`：客户端源 IP 地址
- `username`：MQTT 用户名

### 完整追踪生命周期操作

```bash
export ADMIN_URL="http://127.0.0.1:18081"
export AUTH_HEADER="Authorization: Bearer $TOKEN"

# 1. 为单个客户端创建 15 分钟追踪规则
curl -sf -X POST "$ADMIN_URL/api/v2/traces" \
  -H "$AUTH_HEADER" -H 'Content-Type: application/json' \
  -d '{
    "name": "debug-sensor-01",
    "type": "clientid",
    "filter": "sensor-01",
    "durationMinutes": 15,
    "payloadFormat": "text"
  }' | jq

# 2. 查看追踪列表或单个追踪摘要
curl -sf "$ADMIN_URL/api/v2/traces" -H "$AUTH_HEADER" | jq
curl -sf "$ADMIN_URL/api/v2/traces/debug-sensor-01" -H "$AUTH_HEADER" | jq

# 3. 查询已捕获事件（支持 search、event、limit 可选参数）
curl -sf "$ADMIN_URL/api/v2/traces/debug-sensor-01/logs?limit=100&event=all" \
  -H "$AUTH_HEADER" | jq

# 4. 下载格式化纯文本追踪日志
curl -sf "$ADMIN_URL/api/v2/traces/debug-sensor-01/download" \
  -H "$AUTH_HEADER" | jq -r '.content' > debug-sensor-01.log

# 5. 停止采集（保留缓冲区日志供复盘）
curl -sf -X POST "$ADMIN_URL/api/v2/traces/debug-sensor-01/stop" \
  -H "$AUTH_HEADER" | jq

# 6. 清空已缓存事件（保留追踪规则元信息）
curl -sf -X POST "$ADMIN_URL/api/v2/traces/debug-sensor-01/clear" \
  -H "$AUTH_HEADER" | jq

# 7. 彻底删除追踪规则
curl -sf -X DELETE "$ADMIN_URL/api/v2/traces/debug-sensor-01" \
  -H "$AUTH_HEADER" | jq
```

:::info[交互式接口文档与在线调试]
如需查看 `/api/v2/traces/*`、`/api/v2/status`、`/api/v2/cluster/members`、`/api/v2/rules`、`/api/v2/retained` 及 `/api/v2/node/drain` 的完整请求/响应 Schema，请访问 **[REST API Explorer](/api)**。
:::

## 6. 验证与运维守则 {#obs-verification}

```bash
# 验证运行中的节点已暴露全部 28 个 jmqx_* 指标
curl -sf http://127.0.0.1:18081/metrics | grep -E '^jmqx_' | cut -d'{' -f1 | sort -u | wc -l

# 验证 node 与 role 标签已正确注入
curl -sf http://127.0.0.1:18081/metrics | grep '^jmqx_connections_active'
```

- **追踪缓冲区仅保存在目标节点内存中**：若负载均衡将 `<clientId>` 分配至 `replicant-2`，请在 `replicant-2` 上创建追踪规则（或在 [管理控制台](./admin-console.md) 切换至对应节点）。
- **高峰期避免使用过宽的 `#` 主题追踪**：环形缓冲区虽会安全丢弃溢出事件而不阻塞 Broker，但过宽过滤会迅速挤掉真正需要排查的关键报文。
- **排障结束后及时停止并删除规则**：保持 `/api/v2/status` 中的 `activeTraces` 精简清晰，避免无谓的匹配开销。
