---
sidebar_position: 4
title: "认证（Authentication）"
description: "配置 JMQX 有序认证链（built_in_database、redis、mysql、postgresql、http），涵盖 Caffeine 缓存、虚拟线程舱壁、PasswordHashes 迁移格式与重连风暴防护。"
---

JMQX 通过一条有序、快速失败的认证管线校验 MQTT `CONNECT` 凭据，并在外部后端前内置黑名单前置拦截、有界 Caffeine 内存缓存以及虚拟线程舱壁保护。

## 认证管线 {#auth-pipeline}

```mermaid
flowchart LR
  C["MQTT CONNECT<br/>(clientId, username, password, IP)"] --> BL{"黑名单检查<br/>(clientId / IP)"}
  BL -->|"命中"| R1["立即拒绝<br/>（不访问后端）"]
  BL -->|"未命中"| CACHE{"Caffeine 缓存<br/>200,000 条 · 60s TTL<br/>键：clientId + username + sha256(pw)"}
  CACHE -->|"命中（ALLOW / DENY）"| RES["直接返回缓存结果"]
  CACHE -->|"未命中"| BH{"虚拟线程舱壁<br/>256 并发 · 2048 队列<br/>100ms 超时"}
  BH -->|"饱和 / 超时"| ERR["认证错误<br/>（断开 / 等待重试）"]
  BH -->|"获取许可"| CHAIN["有序 jmqx.auth.chain<br/>首个 Allow -> 放行<br/>首个 Deny -> 拒绝<br/>Not Found -> 下一提供方"]
  CHAIN -->|"全部 Not Found"| REJ["默认拒绝"]
```

每一层的关键保护机制如下：

1. **黑名单优先检查**：命中的 `clientId` 或来源 IP（详见 [授权与黑名单](./authorization.md#blacklist)）在访问缓存或外部数据库前即被直接拒绝。
2. **三元组凭据 Caffeine 缓存**：`CachedAuthProvider` 默认缓存最多 **`200,000` 条**记录（W-TinyLFU 淘汰，TTL 由 `jmqx.auth.cacheMillis` 控制，默认 `60000` ms），缓存键为 `clientId + \0 + username + \0 + sha256(password)`。仅存 SHA-256 摘要可避免明文密码滞留堆内存；同时包含三元组可防止错误密码污染合法客户端的缓存槽位，或攻击者借用他人 `clientId` 复用放行结果。
3. **虚拟线程舱壁**：缓存未命中时通过 `VirtualThreadBulkheadExecutor("jmqx-connect-auth", 256, 2048, 100L)` 异步执行——最大 **`256` 并发**、**`2048` 队列**、**`100ms` 获取超时**——确保数据库或 Webhook 抖动不会阻塞服务活跃会话的 Netty I/O 线程。
4. **有序认证链求值**：
   - **Allow**：立即终止并放行连接。
   - **Deny**（如账号存在但密码错误）：立即终止并拒绝，不再回落至后续提供方。
   - **Not found**：继续评估 `jmqx.auth.chain` 中的下一个提供方。
   - **全部 Not found**：默认拒绝连接。

:::note 空认证链默认行为
将 `jmqx.auth.chain` 留空（`""`）会关闭认证并放行所有连接。生产环境务必至少启用一个提供方，并将**最快 / 命中率最高**的后端放在最前面（例如 `built_in_database,redis,http`）。
:::

## 支持的认证提供方与 YAML 配置 {#providers}

### 1. 内置数据库（`built_in_database`）

用户记录持久化于统一 RocksDB 引擎的 `cf_builtin_auth` 列族并自动在集群节点间同步，可通过控制台 **用户管理** 页面或 Admin API 维护。

```yaml title="config/security-auth.yaml"
jmqx:
  auth:
    chain: built_in_database
    cacheMillis: 60000
    builtInDatabase:
      accountType: username          # username or clientId
      passwordHashAlgorithm: sha256  # plain / md5 / sha / sha256 / sha512 / bcrypt
      saltPosition: suffix           # disable / prefix / suffix
```

### 2. Redis（`redis`）

复用持久化多路复用 Lettuce 连接，从 `{keyPrefix}:{username}` 读取预期密码并交由 [`PasswordHashes`](#password-hashes) 校验。键不存在返回 *not found*；密码不匹配或 Redis 异常返回 *deny*。

```yaml title="config/security-auth.yaml"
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

### 3. MySQL（`mysql`）

基于 HikariCP 连接池。SQL 查询需针对传入的用户名占位符（`?`）在第一列返回存储的密码哈希/值，随后由 [`PasswordHashes`](#password-hashes) 校验。

```yaml title="config/security-auth.yaml"
jmqx:
  auth:
    chain: mysql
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
```

### 4. PostgreSQL（`postgresql`）

与 MySQL 共享相同的 HikariCP 连接池及 `PasswordHashes` 校验语义：

```yaml title="config/security-auth.yaml"
jmqx:
  auth:
    chain: postgresql
    cacheMillis: 60000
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

### 5. HTTP Webhook（`http`）

通过连接池化的 HTTP 请求将认证委托给外部身份服务，支持限流与流水线并发：

```yaml title="config/security-auth.yaml"
jmqx:
  auth:
    chain: http
    cacheMillis: 60000
    http:
      method: POST
      url: http://127.0.0.1:8080/auth/check
      headers: "content-type: application/json"
      tlsEnabled: false
      bodyTemplate: |
        {
          "username": "${username}",
          "password": "${password}"
        }
      poolSize: 4
      rateLimitPerSecond: 0
      requestTimeoutMs: 2000
      connectTimeoutMs: 1500
      pipelineCount: 2
```

## 外部密码哈希格式（`PasswordHashes`） {#password-hashes}

对于 **MySQL**、**PostgreSQL** 和 **Redis**，JMQX 会根据存储值本身的格式自动识别校验算法——因此存量用户表可以**逐行无停机从明文迁移至加盐 PBKDF2，无需额外切换开关**：

| 格式 | 示例结构 | 说明 |
| --- | --- | --- |
| **PBKDF2-HMAC-SHA256** *（推荐）* | ``pbkdf2-sha256$<iterations>$<salt>$<hex>`` | 256 位派生密钥，最高支持 `10,000,000` 次迭代。 |
| **加盐摘要** | ``sha256$<salt>$<hex>`` / ``sha512$<salt>$<hex>`` / ``sha1$<salt>$<hex>`` | 对 `salt + rawPassword` 计算摘要，适合与现有系统共享的存量表。 |
| **bcrypt** | ``$2a$...`` / ``$2b$...`` / ``$2y$...`` | 通过 `BCrypt.checkpw` 校验。 |
| **明文** *（历史兼容）* | 其他不匹配上述前缀的字符串 | 使用 `MessageDigest.isEqual` 执行**常量时间比较**以抵抗时序攻击。 |

## 验证与指标 {#verification}

在启用 `built_in_database` 或 `redis` 的 Broker 上验证 `CONNECT` 凭据：

```bash
# 示例：写入 Redis 凭据（推荐使用 pbkdf2-sha256$...）
redis-cli SET 'jmqx:auth:sensor-01' 'pbkdf2-sha256$120000$mysalt$<hex_digest>'

# 验证 MQTT 客户端成功连接
mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -i dev-01 -u sensor-01 -P 's3cr3t' \
  -t 'test/auth' -m 'ok'
```

在 Prometheus 抓取端点监控认证结果：

- `jmqx_security_auth_success` — 认证通过的 `CONNECT` 计数
- `jmqx_security_auth_failure` — 凭据拒绝计数
- `jmqx_security_auth_error` — 后端错误或舱壁超时计数

控制台完整操作流程请参见 [可观测性与控制台](../deployment-and-ops/observability-and-tracing.md) 和 [端到端教程](../quick-start/end-to-end-tutorial.mdx)。

## 运维注意事项 {#gotchas}

1. **首次启动管理状态库优先**：`jmqx.auth.chain` 及其后端配置仅在**首次启动且 `data/admin-state-rocksdb` 为空时**从 YAML 或 `-D` 参数导入。后续重启一律以持久化的管理状态库为准；若需变更，请通过管理控制台/API 修改（或在非生产环境重置状态库）。
2. **未知提供方快速失败**：在 `jmqx.auth.chain` 中配置未知提供方名称会抛出 `IllegalArgumentException` 并终止启动，**绝不会**静默回退为 `allow_all`。
3. **重连风暴防护**：
   - 保持 `jmqx.auth.cacheMillis` 大于 `0`（默认 `60000` ms），让正负缓存共同吸收重试洪峰。
   - 结合 `jmqx.auth.http.rateLimitPerSecond` 与 `jmqx.broker.rateLimit.connect.*`（见 [限流与流控](./rate-limiting-and-flow-control.md)）削峰限流。
   - 若边缘节点 CPU 受限且可能发生冷缓存重连风暴，请先压测 PBKDF2 迭代次数或 bcrypt cost，避免过度消耗算力。

**相关文档：** [授权（ACL）与黑名单](./authorization.md) · [限流与流控](./rate-limiting-and-flow-control.md) · [端到端教程](../quick-start/end-to-end-tutorial.mdx) · [可观测性与控制台](../deployment-and-ops/observability-and-tracing.md) · [故障演练](../deployment-and-ops/failure-drills.md)
