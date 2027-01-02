---
sidebar_position: 4
title: "Authentication"
description: "Configure JMQX's ordered authentication chain (built_in_database, redis, mysql, postgresql, http) with Caffeine caching, virtual-thread bulkheads, PasswordHashes migration formats, and reconnect-storm defenses."
---

JMQX verifies MQTT `CONNECT` credentials through an ordered, fail-fast authentication pipeline shielded by a pre-auth blacklist check, a bounded Caffeine memory cache, and a virtual-thread bulkhead.

## Authentication Pipeline {#auth-pipeline}

```mermaid
flowchart LR
  C["MQTT CONNECT<br/>(clientId, username, password, IP)"] --> BL{"Blacklist Check<br/>(clientId / IP)"}
  BL -->|"Hit"| R1["Reject Immediately<br/>(No backend call)"]
  BL -->|"Miss"| CACHE{"Caffeine Cache<br/>200,000 entries · 60s TTL<br/>key: clientId + username + sha256(pw)"}
  CACHE -->|"Hit (ALLOW / DENY)"| RES["Return Cached Decision"]
  CACHE -->|"Miss"| BH{"Virtual-Thread Bulkhead<br/>256 concurrent · 2048 queue<br/>100ms timeout"}
  BH -->|"Saturated / Timeout"| ERR["Auth Error<br/>(Disconnect / Retry)"]
  BH -->|"Permit"| CHAIN["Ordered jmqx.auth.chain<br/>1st Allow -> Accept<br/>1st Deny -> Reject<br/>Not Found -> Next Provider"]
  CHAIN -->|"All Not Found"| REJ["Reject by Default"]
```

Key protections built into every hop:

1. **Blacklist check first**: Denied `clientId` or source IP entries (see [Authorization & Blacklist](./authorization.md#blacklist)) are dropped before touching caches or external databases.
2. **Credential-triple Caffeine cache**: `CachedAuthProvider` keeps up to **`200,000` entries** (W-TinyLFU eviction, TTL `jmqx.auth.cacheMillis`, default `60000` ms) keyed by `clientId + \0 + username + \0 + sha256(password)`. Storing only the SHA-256 digest keeps clear-text passwords out of the heap, and including all three fields prevents a wrong password from poisoning a legitimate client's cache slot—or an attacker reusing someone else's `clientId`.
3. **Virtual-thread bulkhead**: Cache misses run inside `VirtualThreadBulkheadExecutor("jmqx-connect-auth", 256, 2048, 100L)`—max **`256` concurrent lookups**, **`2048` queued**, **`100ms` acquire timeout**—so a slow database or webhook never blocks Netty I/O threads serving active sessions.
4. **Ordered chain evaluation**:
   - **Allow**: Stops immediately and accepts the connection.
   - **Deny** (e.g. account exists, wrong password): Stops immediately and rejects without falling through.
   - **Not found**: Proceeds to the next provider in `jmqx.auth.chain`.
   - **All providers return Not found**: Rejects the connection.

:::note Empty Chain Default
Leaving `jmqx.auth.chain: ""` disables authentication and allows all clients. Always configure at least one provider in production and order the **fastest / highest-hit-rate** provider first (for example, `built_in_database,redis,http`).
:::

## Supported Providers & YAML Configuration {#providers}

### 1. Built-In Database (`built_in_database`)

Persists user records in `cf_builtin_auth` inside the unified RocksDB engine and replicates them across cluster nodes. Manage users from the console's **User Management** page or Admin API.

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

### 2. Redis (`redis`)

Uses a persistent multiplexed Lettuce connection to fetch the stored password from `{keyPrefix}:{username}` and verify it using [`PasswordHashes`](#password-hashes). A missing key returns *not found*; a mismatch or Redis failure returns *deny*.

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

### 3. MySQL (`mysql`)

Backed by a HikariCP connection pool. Your SQL query must return the stored password hash/value in the first column for the supplied username parameter (`?`), verified via [`PasswordHashes`](#password-hashes).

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

### 4. PostgreSQL (`postgresql`)

Shares the same HikariCP pooling and `PasswordHashes` verification semantics as MySQL:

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

### 5. HTTP Webhook (`http`)

Delegates authentication to an external identity service using pooled HTTP connections with optional rate limiting and pipelining:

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

## External Password Hash Formats (`PasswordHashes`) {#password-hashes}

For **MySQL**, **PostgreSQL**, and **Redis**, JMQX automatically detects the hash format from the stored value itself—letting you migrate a legacy table from plain text to salted PBKDF2 **row by row without any configuration flag**:

| Format | Example Shape | Notes |
| --- | --- | --- |
| **PBKDF2-HMAC-SHA256** *(recommended)* | ``pbkdf2-sha256$<iterations>$<salt>$<hex>`` | 256-bit derived key; supports up to `10,000,000` iterations. |
| **Salted Digest** | ``sha256$<salt>$<hex>`` / ``sha512$<salt>$<hex>`` / ``sha1$<salt>$<hex>`` | Computes digest over `salt + rawPassword`. Ideal for tables shared with existing systems. |
| **bcrypt** | ``$2a$...`` / ``$2b$...`` / ``$2y$...`` | Verified via `BCrypt.checkpw`. |
| **Plain Text** *(legacy fallback)* | Any other string without a recognized prefix | Compared in **constant time** via `MessageDigest.isEqual` to resist timing side-channels. |

## Verification & Metrics {#verification}

Test a `CONNECT` credential against a broker with `built_in_database` or `redis` enabled:

```bash
# Example: seed a Redis key (plain text or pbkdf2-sha256$... recommended)
redis-cli SET 'jmqx:auth:sensor-01' 'pbkdf2-sha256$120000$mysalt$<hex_digest>'

# Verify MQTT client connects successfully
mosquitto_pub -V mqttv5 -h 127.0.0.1 -p 1883 \
  -i dev-01 -u sensor-01 -P 's3cr3t' \
  -t 'test/auth' -m 'ok'
```

Monitor authentication outcomes on the Prometheus scrape endpoint:

- `jmqx_security_auth_success` — accepted `CONNECT` requests
- `jmqx_security_auth_failure` — rejected credentials
- `jmqx_security_auth_error` — backend errors or bulkhead timeouts

See [Observability & Console](../deployment-and-ops/observability-and-console.md) and the [End-to-End Tutorial](../quick-start/end-to-end-tutorial.mdx) for console workflows.

## Operational Gotchas {#gotchas}

1. **First-start admin state store precedence**: JMQX imports `jmqx.auth.chain` (and provider settings) from YAML or `-D` flags **only on the very first start** when `data/admin-state-rocksdb` is empty. On every subsequent restart, the persisted admin state store wins. To change providers after bootstrap, update them via the Admin Console / API (or reset the admin state store in non-production environments).
2. **Unknown provider fails startup (fail-fast)**: Specifying an unrecognized provider name in `jmqx.auth.chain` throws `IllegalArgumentException` and aborts startup. JMQX **never** silently falls back to `allow_all`.
3. **Reconnect storm protections**:
   - Keep `jmqx.auth.cacheMillis` non-zero (default `60000` ms) so both positive and negative outcomes absorb retry bursts.
   - Use `jmqx.auth.http.rateLimitPerSecond` and `jmqx.broker.rateLimit.connect.*` (see [Rate Limiting & Flow Control](./rate-limiting-and-flow-control.md)) to cap bursty reconnect waves.
   - Avoid excessive PBKDF2 iteration counts or high bcrypt cost factors on CPU-constrained edge nodes when cold-cache storms are expected; benchmark your target cost first.

**Related docs:** [Authorization & Blacklist](./authorization.md) · [Rate Limiting & Flow Control](./rate-limiting-and-flow-control.md) · [End-to-End Tutorial](../quick-start/end-to-end-tutorial.mdx) · [Observability & Console](../deployment-and-ops/observability-and-console.md) · [Failure Drills](../deployment-and-ops/failure-drills.md)
