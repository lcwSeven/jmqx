---
sidebar_position: 1
title: "连接认证（Authentication）"
description: "JMQX 支持按顺序执行的认证链，可组合内置用户库、Redis、MySQL、PostgreSQL 与外部 HTTP 服务。内置内存缓存与异步并发保护机制可在海量设备重连风暴下保护后端数据库与接口稳定。"
---

JMQX 支持按顺序执行的认证链，可组合内置用户库、Redis、MySQL、PostgreSQL 与外部 HTTP 服务。内置内存缓存与异步并发保护机制可在海量设备重连风暴下保护后端数据库与接口稳定。

## 认证执行流程与保护机制 {#auth-pipeline}

客户端发起 MQTT `CONNECT` 时，JMQX 会按以下顺序完成身份校验：

1. **黑名单优先拦截**：在执行任何认证源前，先检查 `clientId` 与客户端 IP 是否命中黑名单；命中则立即拒绝连接，不消耗后端资源。
2. **内存认证缓存**：默认启用内存缓存（容量上限 `200,000` 条，TTL 由 `jmqx.auth.cacheMillis` 控制，默认 `60000` ms），同时缓存成功与失败结果，大幅降低设备批量重连时对外部数据库或 HTTP 服务的冲击。
3. **异步并发保护**：缓存未命中时，外部认证请求会异步执行并受并发上限保护（默认最多 `256` 个并发外部查询）。即使后端数据库或 HTTP 服务变慢，也不会阻塞已建立的 MQTT 连接。
4. **认证链顺序评估**：按 `jmqx.auth.chain`（逗号分隔）依次调用各认证源：
  - 某一步返回**允许**：立即放行连接。
  - 某一步返回**拒绝**（例如账号存在但密码错误）：立即拒绝，不再尝试后续认证源。
  - 某一步返回**未找到**（例如该库中无此账号）：继续尝试链中的下一个认证源。
  - 所有认证源均未找到：默认拒绝连接。

:::note[默认行为与推荐顺序]
当 `jmqx.auth.chain` 留空（`""`）时，表示未启用任何认证源，所有连接默认放行。生产环境建议开启至少一个认证源，并将**命中率高、延迟低**的源排在前面（如 `built_in_database,redis,http`）。
:::

## 内置用户库（`built_in_database`） {#auth-builtin}

内置用户库数据持久化保存在 JMQX 集群内部并自动同步到各节点，适合中小型设备规模、管理账号或网关凭据。你可以在管理控制台的「用户管理」页面手动新增、修改或批量导入用户。

```ini title="config/security-auth.yaml"
jmqx:
  auth:
    chain: built_in_database
    cacheMillis: 60000
    builtInDatabase:
      accountType: username          # username 或 clientId
      passwordHashAlgorithm: sha256  # plain / md5 / sha / sha256 / sha512 / bcrypt
      saltPosition: suffix           # disable / prefix / suffix
```

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `accountType` | `username` | 使用 MQTT `username` 或 `clientId` 作为登录账号。 |
| `passwordHashAlgorithm` | `sha256` | 密码哈希算法。`plain`、`md5`、`sha`、`sha256`、`sha512` 校验开销低；`bcrypt` 安全性更高，适合高敏感账号。 |
| `saltPosition` | `suffix` | 加盐拼接方式：不加盐（`disable`）、前置（`prefix`）或后置（`suffix`）。 |

## Redis 认证（`redis`） {#auth-redis}

JMQX 会复用与 Redis 之间的长连接，避免高频建连开销。认证时按 `{keyPrefix}:{username}` 读取期望密码并与客户端提交的密码比对。若键不存在则返回“未找到”（继续评估链中的下一个源）；若密码不匹配或 Redis 访问超时/异常则返回“拒绝”。

```ini title="config/security-auth.yaml"
jmqx:
  auth:
    chain: redis
    cacheMillis: 60000
    redis:
      host: 127.0.0.1
      port: 6379
      password: ""
      db: 0
      keyPrefix: jmqx:auth
      timeoutMs: 2000
```

```bash title="Redis 数据示例"
# 键格式：{keyPrefix}:{username}，值为期望密码
SET jmqx:auth:device-01 "secret-pass"
SET jmqx:auth:sensor-gate-02 "g8Kp!2vQ"
```

## MySQL / PostgreSQL 认证（`mysql` / `postgresql`） {#auth-db}

适合直接复用现有业务数据库中的设备或用户表。JMQX 内置数据库连接池，通过 `pool` 参数控制连接数与生命周期。`query` 必须包含一个 `?` 占位符（绑定为 `username`），并在结果集第一列返回用于比对的期望密码。

```sql title="SQL 建表与示例数据"
CREATE TABLE mqtt_user (
  username VARCHAR(128) PRIMARY KEY,
  password VARCHAR(255) NOT NULL
);

INSERT INTO mqtt_user (username, password) VALUES ('device-01', 'secret-pass');
```

```ini title="config/security-auth.yaml"
jmqx:
  auth:
    chain: mysql   # 或 postgresql
    cacheMillis: 60000
    mysql:
      url: jdbc:mysql://127.0.0.1:3306/jmqx
      user: root
      password: ""
      query: "SELECT password FROM mqtt_user WHERE username = ?"
      pool:
        minIdle: 1
        maxSize: 8
        connectionTimeoutMs: 3000
        idleTimeoutMs: 60000
        maxLifetimeMs: 600000
    postgresql:
      url: jdbc:postgresql://127.0.0.1:5432/jmqx
      user: postgres
      password: ""
      query: "SELECT password FROM mqtt_user WHERE username = ?"
      pool:
        minIdle: 1
        maxSize: 8
        connectionTimeoutMs: 3000
        idleTimeoutMs: 60000
        maxLifetimeMs: 600000
```

:::tip[密码哈希格式与数据库安全建议]
MySQL 与 PostgreSQL 认证源除明文外，已支持 `pbkdf2`、加盐 `sha256` 和 `bcrypt` 哈希的常量时间校验；未命中行时返回“未找到”并继续评估后续认证链。请务必在数据库侧启用最小权限只读账号，并做好内网隔离或 TLS 传输加密。
:::

## HTTP 外部认证与组合链（`http`） {#auth-http}

当你需要对接自有 IAM、OAuth 网关或设备注册中心时，可配置 HTTP Webhook 认证源。支持自定义请求方法（`POST` / `PUT` / `GET`）、请求头、TLS、JSON 请求体模板（支持 `${clientId}`、`${username}`、`${password}`）、并发连接池与限流保护。

```ini title="config/security-auth.yaml"
jmqx:
  auth:
    # 推荐按“低延迟/高命中 → 外部服务”排序
    chain: built_in_database,redis,http
    cacheMillis: 60000
    http:
      method: POST
      url: http://127.0.0.1:8080/auth/check
      headers: "content-type: application/json"
      tlsEnabled: false
      bodyTemplate: |
        {
          "clientId": "${clientId}",
          "username": "${username}",
          "password": "${password}"
        }
      poolSize: 4
      rateLimitPerSecond: 0     # 0 表示不限流；建议按后端承载能力设置
      requestTimeoutMs: 2000
      connectTimeoutMs: 1500
      pipelineCount: 2
```

HTTP 认证接口返回值约定（不区分大小写）：

| 认证结果 | 可接受的响应体示例 | 后续行为 |
| --- | --- | --- |
| **允许** | `{"allow":true}`、`allow` 或 `true` | 认证通过，允许连接。 |
| **未找到** | `{"notFound":true}`、`{"not_found":true}`、`not_found` 或 `notfound` | 继续评估认证链中的下一个源。 |
| **拒绝** | 其他任意响应、超时、网络错误或触发限流 | 立即拒绝连接。 |

:::note[大规模重连防护建议]
在数万台设备同时上电或网络抖动恢复时，建议：合理增大 `jmqx.auth.cacheMillis`（例如 `60000`–`300000` ms），为外部 HTTP 源配置 `rateLimitPerSecond`，并在设备端增加随机重连退避（Jitter）。
:::
