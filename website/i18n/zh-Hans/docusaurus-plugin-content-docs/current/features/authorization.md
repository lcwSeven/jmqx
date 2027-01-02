---
sidebar_position: 5
title: "授权（ACL）与黑名单"
description: "通过超级用户规则、50 万级缓存、每通道保序异步 ACL 校验、file/redis/http 后端以及集群同步黑名单实现主题级 PUBLISH/SUBSCRIBE 权限控制。"
---

JMQX 在认证之后执行主题级授权（`PUBLISH` 与 `SUBSCRIBE`），并在 `CONNECT` 认证**之前**先执行集群同步的**黑名单（Blacklist）**拦截。

## 授权管线 {#acl-pipeline}

```mermaid
flowchart LR
  OP["PUBLISH / SUBSCRIBE<br/>(clientId, username, topic, action)"] --> SU{"是否超级用户？"}
  SU -->|"是（且非 $SYS / $share 发布）"| ALLOW["ALLOW"]
  SU -->|"否（或保留命名空间）"| CACHE{"Caffeine 缓存<br/>500,000 条 · 60s TTL<br/>键：(clientId, username, topic, action)"}
  CACHE -->|"命中"| DEC["返回缓存判定"]
  CACHE -->|"未命中"| SEQ["ChannelTaskSequencer<br/>（保证 PUBLISH 顺序）"]
  SEQ --> BH{"虚拟线程舱壁<br/>512 并发 · 4096 队列<br/>100ms 超时"}
  BH --> CHAIN["有序 jmqx.acl.chain<br/>(file · redis · http)"]
  CHAIN -->|"无匹配规则"| DEF["jmqx.acl.defaultAllow<br/>（默认：false -> DENY）"]
```

关键运行时行为：

- **超级用户跳过（含保留命名空间保护）**：超级用户绕过 ACL 查询，但**不包含**向 `$SYS/` 与 `$share/` 的发布操作。禁止向 `$share/` 发布——即使超级用户也不例外；内部看板会话（客户端 ID 前缀 `admin-`）仅限于订阅看板 `$SYS` 数据流。
- **内存 ACL 缓存**：`CachedAclAuthorizer` 最多缓存 **`500,000` 条**记录（W-TinyLFU 淘汰，TTL 由 `jmqx.acl.cacheMillis` 控制，默认 `60000` ms），缓存键为 `(clientId, username, topic, action)`。
- **虚拟线程舱壁**：异步校验运行在 `VirtualThreadBulkheadExecutor("jmqx-publish-acl", 512, 4096, 100L)` 上——最大 **`512` 并发**、**`4096` 队列**、**`100ms` 超时**。
- **每通道保序（`ChannelTaskSequencer`）**：当某条 `PUBLISH` 缓存未命中并转入异步校验时，同一 Netty 通道上的后续发布会在 `ChannelTaskSequencer` 中排队等待，防止消息 `N+1`（缓存命中）反超消息 `N`（缓存未命中）。
- **默认策略**：无任何规则或提供方匹配时由 `jmqx.acl.defaultAllow` 决定（默认 `false`，失败关闭）。注意将 `jmqx.acl.chain` 留空（`""`）会关闭 ACL 并放行所有操作。
- **`CONNECT` 阶段遗嘱主题校验**：JMQX 会在 `CONNECT` 时对客户端遗嘱主题执行 `PUBLISH` ACL 检查（见 [保留消息与遗嘱消息](./retained-and-will.md)）。

## 支持的提供方与配置 {#providers}

```yaml title="config/security-acl.yaml"
jmqx:
  acl:
    # Ordered ACL chain. Empty means no ACL provider configured, which allows all.
    chain: ""
    # Default behavior when no ACL rule/plugin match is found.
    defaultAllow: false
    # ACL cache ttl in milliseconds.
    cacheMillis: 60000
    # HTTP ACL backend.
    http:
      url: http://127.0.0.1:8080/acl/check
      timeoutMs: 2000
      bodyTemplate: |
        {
          "clientId": "${clientId}",
          "username": "${username}",
          "topic": "${topic}",
          "action": "${action}"
        }
    # Redis ACL backend.
    redis:
      host: 127.0.0.1
      port: 6379
      password: ""
      db: 0
      keyPrefix: jmqx:acl
      timeoutMs: 2000
    # File ACL backend.
    file:
      path: acl-rules.txt
```

### 1. 文件（`file`）

从 `jmqx.acl.file.path`（默认 `acl-rules.txt`）加载规则，按**首条匹配生效（first-match wins）**顺序评估。空行和 `#` 注释会被忽略；主题过滤器 `*` 会归一化为 `#`。

格式：`<allow|deny> <publish|subscribe|*> <username|*> <topicFilter>`

```text title="acl-rules.txt"
# 允许网关用户发布遥测并订阅命令
allow publish gateway-01 factory/line1/#
allow subscribe gateway-01 cmd/line1/+

# 禁止所有人向 $SYS 发布
deny publish * $SYS/#

# 兜底拒绝
deny * * #
```

:::warning `file` ACL 不支持 `%c` / `%u` 占位符替换
`FileAclAuthorizer` 仅按字面量匹配 `username`（或 `*` 匹配任意用户），并通过 `TopicMatcher` 匹配主题过滤器，**不会**替换 `%c` 或 `%u` 占位符。如需按客户端 ID 或用户名动态隔离主题，请使用 `redis` 或 `http` 提供方。
:::

### 2. Redis（`redis`）

通过持久化 Lettuce 连接发起**单次 RTT 的 `MGET`**，按如下 **6 键优先级表**评估（首个命中的键生效；空或缺失的用户名映射为 `anonymous`）：

| 优先级 | Redis 键模式 | 匹配范围 |
| --- | --- | --- |
| 1 | `{keyPrefix}:{action}:{username}:{topic}` | 精确动作 + 用户 + 主题 |
| 2 | `{keyPrefix}:{action}:{username}:*` | 精确动作 + 用户 + 任意主题 |
| 3 | `{keyPrefix}:{action}:*:{topic}` | 精确动作 + 任意用户 + 精确主题 |
| 4 | `{keyPrefix}:{action}:*:*` | 精确动作 + 任意用户 + 任意主题 |
| 5 | `{keyPrefix}:*:{username}:{topic}` | 任意动作 + 精确用户 + 精确主题 |
| 6 | `{keyPrefix}:*:*:*` | 全局兜底规则 |

支持的值（不区分大小写）：`allow`、`true`、`1` → **ALLOW**；`deny`、`false`、`0` → **DENY**。Redis 异常返回 *not found*（交由下一提供方或 `defaultAllow` 决定）。

### 3. HTTP Webhook（`http`）

使用 `jmqx.acl.http.bodyTemplate` 向外部策略服务发起 HTTP POST。支持的模板占位符：

- `${clientId}` — MQTT 客户端标识
- `${username}` — 已认证用户名
- `${topic}` — 目标主题（发布主题或订阅过滤器）
- `${action}` — `publish` 或 `subscribe`

## 集群同步黑名单（`/api/v1/blacklist`） {#blacklist}

黑名单在 `CONNECT` 认证**之前**直接拦截恶意 `clientId` 或来源 IP，并通过 Core 法定人数在集群内同步。

通过 Admin API（`/api/v1/blacklist`）管理黑名单条目：

```bash
# 查看当前生效的黑名单
curl -u "admin:$ADMIN_PASSWORD" \
  http://127.0.0.1:18081/api/v1/blacklist

# 封禁指定 clientId（type 默认 "clientId"，亦支持 "ip"）
curl -X POST -u "admin:$ADMIN_PASSWORD" \
  -H "Content-Type: application/json" \
  -d '{"type":"clientId","value":"rogue-device-9"}' \
  http://127.0.0.1:18081/api/v1/blacklist

# 按类型和值移除条目
curl -X DELETE -u "admin:$ADMIN_PASSWORD" \
  http://127.0.0.1:18081/api/v1/blacklist/clientId/rogue-device-9
```

:::tip 端口与 TLS 提示
端口 `18081` 为默认绑定在回环地址的 `jmqx.admin.panel.port`。认证与 TLS 配置详见 [可观测性与控制台](../deployment-and-ops/observability-and-console.md)。
:::

## 指标与运维注意事项 {#gotchas}

在 Prometheus 监控以下 ACL 指标：

- `jmqx_security_acl_allow` — 允许的 `PUBLISH` / `SUBSCRIBE` 次数
- `jmqx_security_acl_deny` — 拒绝次数

运维注意事项：

1. **首次启动管理状态库优先**：与 [认证（Authentication）](./authentication.md#gotchas) 相同，`jmqx.acl.chain` 及后端配置仅在**首次启动且 `data/admin-state-rocksdb` 为空时**从 YAML 或 `-D` 导入；后续重启以持久化的管理状态库为准。
2. **未知提供方快速失败**：`jmqx.acl.chain` 中出现未知提供方名称会抛出 `IllegalArgumentException` 并终止启动，**绝不会**静默回退为 `allow_all`。
3. **缓存 TTL 与即时吊销**：`cacheMillis: 60000` 下，规则变更最多需等待 60 秒对已缓存的 `(clientId, username, topic, action)` 生效。需立即断连时请使用黑名单或踢出会话。
4. **保持 `defaultAllow: false`**：将 `defaultAllow` 设为 `true` 会导致规则拼写错误或 Redis 不可用演变为全量放行。

**相关文档：** [认证（Authentication）](./authentication.md) · [保留消息与遗嘱消息](./retained-and-will.md) · [限流与流控](./rate-limiting-and-flow-control.md) · [可观测性与控制台](../deployment-and-ops/observability-and-console.md) · [故障演练](../deployment-and-ops/failure-drills.md)
