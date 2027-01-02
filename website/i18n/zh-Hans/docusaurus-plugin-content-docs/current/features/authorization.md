---
sidebar_position: 2
title: "发布订阅授权（ACL）与黑名单"
description: "精细控制每个客户端允许或拒绝执行哪些主题的 PUBLISH 与 SUBSCRIBE 操作。支持本地规则文件、Redis 与 HTTP 回调，并可结合缓存 TTL 调优与全集群黑名单实现秒级异常设备阻断。"
---

精细控制每个客户端允许或拒绝执行哪些主题的 PUBLISH 与 SUBSCRIBE 操作。支持本地规则文件、Redis 与 HTTP 回调，并可结合缓存 TTL 调优与全集群黑名单实现秒级异常设备阻断。

## ACL 评估机制与缓存调优 {#acl-pipeline}

客户端每次发起 `PUBLISH` 或 `SUBSCRIBE` 操作时，JMQX 按以下规则决定是否放行：

- **认证链顺序与兜底策略**：按 `jmqx.acl.chain` 顺序依次检查，首个返回“允许”或“拒绝”的源立即生效；若全部返回“未找到”，则采用 `jmqx.acl.defaultAllow`（默认 `false`，遵循最小权限原则）。当 `jmqx.acl.chain` 留空（`""`）时，默认允许所有发布订阅。
- **超级用户放行**：由内置用户库或管理员登录标记为超级用户（`superuser=true`）的会话直接跳过 ACL 校验。
- **内存缓存与异步并发保护**：默认启用 ACL 内存缓存（容量上限 `500,000` 条，TTL 由 `jmqx.acl.cacheMillis` 控制，默认 `60000` ms）。缓存未命中时异步查询后端并受并发上限保护（默认 `512`），同时保持同一客户端的发布消息顺序。

| 业务场景 | 建议 `cacheMillis` | 权衡说明 |
| --- | --- | --- |
| 常规生产环境 | `60000`（默认） | 兼顾权限变更生效速度与外部数据库/HTTP 负载。 |
| 权限频繁动态调整 | `5000` – `15000` | 权限回收更快，但会增加 Redis / HTTP 查询量。 |
| 设备主题权限基本固定 | `300000` 或更高 | 最大化命中率，显著降低高频发布场景的后端压力。 |

## 本地规则文件（`file`） {#acl-file}

零外部依赖，适合规则相对稳定、通过配置发布管理的环境。文件路径通过 `jmqx.acl.file.path` 指定（默认 `acl-rules.txt`）。规则按从上到下的顺序匹配，**首条命中即生效**。

每行格式为：`   `。支持 `#` 注释，主题过滤器支持 MQTT 通配符 `+`（单层）和 `#`（多层），主题写成 `*` 时等价于 `#`。

```ini title="config/security-acl.yaml"
jmqx:
  acl:
    chain: file
    defaultAllow: false
    cacheMillis: 60000
    file:
      path: acl-rules.txt
```

```bash title="acl-rules.txt"
# 允许设备上报自身遥测数据
allow publish device-01 sensors/device-01/#
# 允许业务服务订阅全部传感器的 data 主题
allow subscribe backend sensors/+/data
# 禁止普通客户端发布到系统主题
deny publish * $SYS/#
# 允许所有客户端订阅 public 下的公开主题
allow subscribe * public/#
# 允许网关对所有主题执行发布与订阅
allow * gateway-01 #
```

:::warning[关于主题占位符 `%c` 与 `%u` 的说明]
在 MQTT ACL 设计中，常使用 `%c`（代表 `clientId`）与 `%u`（代表 `username`）动态限制“设备只能访问自己的主题”（如 `devices/%c/telemetry` 或 `users/%u/#`）。请注意：**JMQX 当前内置的 `acl-rules.txt` 文件匹配器仅支持字面量与 `+` / `#` 通配符，暂不会自动替换 `%c` / `%u`**。如需按设备 ID 或用户名动态隔离主题权限，请使用下方的 **Redis ACL** 或 **HTTP ACL**（HTTP 请求体中会直接传入 `${clientId}` 与 `${username}`）。
:::

## Redis ACL（`redis`） {#acl-redis}

适合需要实时更新成千上万设备权限的场景。每次鉴权时，JMQX 会通过**单次网络往返一次性拉取 6 个候选规则键**，显著降低鉴权延迟。随后按从精确到通配的固定优先级匹配，键值为 `allow` / `true` / `1` 表示允许，`deny` / `false` / `0` 表示拒绝（不区分大小写）。未提供用户名时按 `anonymous` 处理。

```ini title="config/security-acl.yaml"
jmqx:
  acl:
    chain: redis
    defaultAllow: false
    cacheMillis: 60000
    redis:
      host: 127.0.0.1
      port: 6379
      password: ""
      db: 0
      keyPrefix: jmqx:acl
      timeoutMs: 2000
```

| 优先级 | Redis Key 模式 | 说明 |
| --- | --- | --- |
| 1 | `{prefix}:{action}:{username}:{topic}` | 最精确：指定动作 + 用户名 + 主题 |
| 2 | `{prefix}:{action}:{username}:*` | 指定动作 + 用户名 + 全部主题 |
| 3 | `{prefix}:{action}:*:{topic}` | 指定动作 + 全部用户 + 指定主题 |
| 4 | `{prefix}:{action}:*:*` | 指定动作的全局规则 |
| 5 | `{prefix}:*:{username}:{topic}` | 全部动作 + 用户名 + 主题 |
| 6 | `{prefix}:*:*:*` | 全局兜底规则 |

```bash title="Redis CLI 示例"
# 允许 device-01 发布到 sensors/room1/data
SET jmqx:acl:publish:device-01:sensors/room1/data allow
# 禁止 device-01 订阅任何主题
SET jmqx:acl:subscribe:device-01:* deny
# 全局允许订阅 public/status
SET jmqx:acl:subscribe:*:public/status allow
```

## HTTP ACL 配置（`http`） {#acl-http}

适合结合复杂业务规则（如多租户隔离、设备归属关系、动态 `%c` / `%u` 主题校验）的外部授权系统。JMQX 会向配置的 URL 发送 `POST` JSON 请求，支持占位符 `${clientId}`、`${username}`、`${topic}` 与 `${action}`（取值 `publish` 或 `subscribe`）。

```ini title="config/security-acl.yaml"
jmqx:
  acl:
    chain: file,redis,http
    defaultAllow: false
    cacheMillis: 60000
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
```

HTTP 授权接口返回值约定（不区分大小写）：

- **允许**：`{"allow":true}`、`allow` 或 `true`
- **拒绝**：`{"allow":false}`、`deny` 或 `false`
- **未找到**：其他响应体、网络失败或超时；会继续评估后续 ACL 源，全部未命中时由 `defaultAllow` 决定。

## 黑名单与集群即时阻断 {#acl-blacklist}

对于异常刷量、凭据泄露或已被淘汰的设备，可通过黑名单按 `clientId` 或客户端 `ip`（精确匹配）快速阻断。规则保存后会**自动同步至全集群所有节点**，立即断开命中的在线连接，并直接拒绝后续新建连接。

你可以在管理控制台的「黑名单」页面操作，也可以通过管理 API 自动化封禁与解封：

```bash title="bash（黑名单管理 API 示例）"
# 1. 查询当前黑名单
# 管理接口需要认证（HTTP Basic 或登录换取的 Bearer Token）；ADMIN_PASSWORD 为管理员口令
curl -s -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist

# 2. 按 clientId 拉黑设备（type 支持 clientId 或 ip）
curl -X POST -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \
  -H "Content-Type: application/json" \
  -d '{"type":"clientId","value":"rogue-device-01"}'

# 3. 按客户端 IP 拉黑
curl -X POST -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \
  -H "Content-Type: application/json" \
  -d '{"type":"ip","value":"203.0.113.42"}'

# 4. 解除黑名单（路径参数：{type}/{value}）
curl -X DELETE -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist/clientId/rogue-device-01
```

:::note[提示]
以上 API 调用需携带管理控制台认证凭证（具体地址、端口与令牌配置请参考部署配置）。黑名单仅做精确匹配，若需封禁整个网段，建议在负载均衡器或防火墙层协同拦截。
:::
