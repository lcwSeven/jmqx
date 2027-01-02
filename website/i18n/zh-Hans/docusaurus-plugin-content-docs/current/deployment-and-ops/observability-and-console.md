---
sidebar_position: 3
title: "监控告警、REST API v2 与控制台"
description: "开箱提供 Prometheus 指标采集端点、可直接导入的 Grafana 监控大盘（deploy/monitoring/grafana-dashboard.json）、Alertmanager 告警规则、REST API v2 以及内嵌 Web 管理控制台。"
---

开箱提供 Prometheus 指标采集端点、可直接导入的 Grafana 监控大盘（deploy/monitoring/grafana-dashboard.json）、Alertmanager 告警规则、REST API v2 以及内嵌 Web 管理控制台。

## Prometheus 核心指标清单（`/metrics`） {#obs-metrics}

| 指标名 | 说明 |
| --- | --- |
| `jmqx_connections_active` | 当前活跃 TCP / WS 连接数 |
| `jmqx_sessions_active` | 当前在线会话数 |
| `jmqx_bytes_inbound` / `jmqx_bytes_outbound` | 累计入站 / 出站字节数（建议用 `rate(...[1m])`） |
| `jmqx_retained_entries` / `bytes` / `evicted` | Retained 消息条数、占用字节与累计驱逐数 |
| `jmqx_security_auth_success` / `failure` / `error` | 连接认证成功、拒绝与后端异常数 |
| `jmqx_security_acl_allow` / `deny` | 发布 ACL 放行与拒绝数 |
| `jmqx_cluster_members_active` | 当前租约有效的集群成员数 |
| `jmqx_cluster_forward_dispatched` / `jmqx_cluster_forward_dropped` / `jmqx_cluster_forward_queue_size` | 跨节点异步转发已派发数、丢弃数与当前队列积压 |
| `jmqx_rules_count` | 活跃 SQL 规则数量 |
| `jmqx_node_draining` | `1` 表示排水中，`0` 表示正常服务 |
| `jvm_memory_used_bytes` / `jvm_gc_pause_seconds_max` | JVM 堆内存与 ZGC 最大停顿秒数 |

## 推荐 Prometheus 告警规则（PromQL） {#obs-alerts}

```yaml title="jmqx-alerts.yml"
groups:
  - name: jmqx-broker
    rules:
      - alert: JmqxHighGcPause
        expr: jvm_gc_pause_seconds_max > 0.05
        for: 2m
        labels: { severity: warning }
        annotations:
          summary: "JMQX ZGC 最大停顿超过 50ms (node={{ $labels.node }})"

      - alert: JmqxAuthErrorSpike
        expr: rate(jmqx_security_auth_error[2m]) > 5
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX 外部认证源异常率飙升 (node={{ $labels.node }})"

      - alert: JmqxClusterMemberDown
        expr: min(jmqx_cluster_members_active) < 3
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX 活跃集群成员低于 3 个"

      - alert: JmqxRetainedEvicting
        expr: rate(jmqx_retained_evicted[5m]) > 10
        for: 5m
        labels: { severity: warning }
        annotations:
          summary: "JMQX Retained 存储持续触发 LRU 驱逐"
```

## REST API v2 全量接口（Basic Auth 或 Bearer Token） {#obs-api}

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v2/status` | 节点 ID、角色、JDK 版本、连接/会话、堆内存、排水状态、规则数 |
| GET | `/api/v2/cluster/members` | 活跃集群成员租约列表 |
| GET | `/api/v2/rules` | 全部规则与匹配/Sink 指标（`evaluated/matched/failed/delivered/dropped/deadLetter`） |
| POST | `/api/v2/rules` | 校验 SQL、创建/更新规则并在集群内复制持久化 |
| DELETE | `/api/v2/rules/{id}` | 删除规则并释放其 Sink 资源（全集群同步） |
| GET | `/api/v2/node/drain` | 查询排水进度与剩余会话数 |
| POST | `/api/v2/node/drain` | 按指定速率启动优雅排水 |
| GET | `/api/v2/traces` | 查询全部活跃与已结束的日志追踪规则 |
| POST | `/api/v2/traces` | 创建追踪规则（`type`：`clientid` / `topic` / `ip`，`durationMinutes`，`payloadFormat`） |
| GET | `/api/v2/traces/{name}` | 查询指定追踪规则摘要 |
| GET | `/api/v2/traces/{name}/logs` | 检索捕获的追踪事件（支持 `search`、`event`、`limit`） |
| POST | `/api/v2/traces/{name}/stop` | 停止指定追踪规则 |
| POST | `/api/v2/traces/{name}/clear` | 清空指定追踪规则缓存日志 |
| DELETE | `/api/v2/traces/{name}` | 删除追踪规则及其缓存事件 |

```json title="GET /api/v2/status 响应示例"
{
  "nodeId": "core-0",
  "nodeRole": "CORE",
  "nodeIp": "10.244.0.12",
  "javaVersion": "25.0.1",
  "activeConnections": 12450,
  "activeSessions": 12450,
  "draining": false,
  "heapUsedBytes": 512000000,
  "heapMaxBytes": 2147483648,
  "ruleCount": 3,
  "activeTraces": 1
}
```

## 实时日志追踪（`/api/v2/traces`） {#obs-trace}

无需调低全局日志级别即可精准定位异常设备或路由问题。追踪规则支持按 `clientid`、`topic` 或 `ip` 过滤，带时长上限（默认 30 分钟，最长 7 天），并支持 `text` / `hex` 载荷格式：

```bash title="创建并检索追踪规则"
# 1. 对指定客户端开启 15 分钟日志追踪
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces \
  -H 'Content-Type: application/json' \
  -d '{"name":"debug-dev-01","type":"clientid","filter":"dev-01","durationMinutes":15,"payloadFormat":"text"}'

# 2. 获取最近匹配的追踪事件
curl -u admin:"$ADMIN_PASSWORD" "http://127.0.0.1:18081/api/v2/traces/debug-dev-01/logs?limit=100"

# 3. 排查完毕后停止并删除规则
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces/debug-dev-01/stop
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/traces/debug-dev-01
```

## 内嵌 Web 管理控制台（`/admin/`） {#obs-console}

你可以直接在 [REST API 文档浏览器](/api) 中交互式浏览全部接口、参数与 `curl` 示例，或查看原始 OpenAPI 3.0.3 规范文件 [docs/openapi.yaml ↗](https://github.com/lcwSeven/jmqx/blob/master/docs/openapi.yaml)。

访问 `http://<node>:18081/admin/`，除集群概览、客户端、黑名单、Auth/ACL、内置用户与桥接管理外，控制台还提供三个专用运维页面：

- **SQL 规则引擎**：可视化管理全部规则、实时查看 `eval / match / fail` 与各 Sink 的 `delivered / dropped / dlq` 指标，提供 `republish / webhook / kafka / jdbc / log`（及自定义 SPI）动态表单。
- **日志追踪**：按 Client ID、Topic 或 IP 创建临时追踪规则，实时检索筛选 MQTT 事件并支持清空与删除。
- **节点运维**：实时展示节点状态卡片、活跃集群成员租约表，以及带二次确认弹窗的优雅排水控制台。
