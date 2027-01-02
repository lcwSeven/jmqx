---
sidebar_position: 1
title: "Authentication"
description: "JMQX provides an ordered authentication chain that combines the built-in user store, Redis, MySQL, PostgreSQL, and external HTTP webhooks. Built-in in-memory caching and concurrency protection shield your databases and APIs during mass device reconnects."
---

JMQX provides an ordered authentication chain that combines the built-in user store, Redis, MySQL, PostgreSQL, and external HTTP webhooks. Built-in in-memory caching and concurrency protection shield your databases and APIs during mass device reconnects.

## Execution Flow & Protection Mechanisms {#auth-pipeline}

When a client sends an MQTT `CONNECT` packet, JMQX verifies its identity in the following order:

1. **Blacklist check first**: Before calling any authentication backend, JMQX checks whether the `clientId` or client IP is blacklisted. Matches are rejected immediately without touching external services.
2. **In-memory authentication cache**: An in-memory cache is enabled by default (up to `200,000` entries, TTL controlled by `jmqx.auth.cacheMillis`, default `60000` ms). Both positive and negative results are cached to prevent reconnect storms from overwhelming external databases or HTTP servers.
3. **Async concurrency protection**: On a cache miss, external lookups run asynchronously with bounded concurrency (default max `256` concurrent requests). Even if a database or webhook slows down, active MQTT sessions remain responsive.
4. **Ordered chain evaluation**: Providers listed in `jmqx.auth.chain` (comma-separated) are evaluated sequentially:
  - **Allow**: Stops immediately and accepts the connection.
  - **Deny** (for example, a matched user with a wrong password): Stops immediately and rejects the connection without falling through to later providers.
  - **Not found** (for example, the account does not exist in this backend): Continues to the next provider in the chain.
  - **All providers return not found**: Rejects the connection by default.

:::note[Default Behavior & Recommended Ordering]
Leaving `jmqx.auth.chain` empty (`""`) disables authentication and allows all connections. In production, enable at least one provider and place **fastest / highest-hit-rate** sources first (for example, `built_in_database,redis,http`).
:::

## Built-In Database (`built_in_database`) {#auth-builtin}

Built-in user records are stored persistently in JMQX and synchronized automatically across cluster nodes, making them ideal for small-to-medium device fleets, gateways, and operator credentials. Add, edit, or bulk-import users from the **User Management** page in the admin console.

```ini title="config/security-auth.yaml"
jmqx:
  auth:
    chain: built_in_database
    cacheMillis: 60000
    builtInDatabase:
      accountType: username          # username or clientId
      passwordHashAlgorithm: sha256  # plain / md5 / sha / sha256 / sha512 / bcrypt
      saltPosition: suffix           # disable / prefix / suffix
```

| Setting | Default | Description |
| --- | --- | --- |
| `accountType` | `username` | Uses either MQTT `username` or `clientId` as the account lookup key. |
| `passwordHashAlgorithm` | `sha256` | Password hashing algorithm. `plain`, `md5`, `sha`, `sha256`, and `sha512` have low verification overhead; `bcrypt` offers stronger protection for sensitive accounts. |
| `saltPosition` | `suffix` | Controls how the salt is combined with the password: `disable`, `prefix`, or `suffix`. |

## Redis Authentication (`redis`) {#auth-redis}

JMQX reuses a persistent connection to Redis to avoid per-connect overhead during bursts. It reads the expected password from `{keyPrefix}:{username}` and compares it with the client password. A missing key returns *not found* (falling through to the next provider); a password mismatch, timeout, or Redis error returns *deny*.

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

```bash title="Redis data example"
# Key format: {keyPrefix}:{username}, value is the expected password
SET jmqx:auth:device-01 "secret-pass"
SET jmqx:auth:sensor-gate-02 "g8Kp!2vQ"
```

## MySQL / PostgreSQL Authentication (`mysql` / `postgresql`) {#auth-db}

Use an existing device or user table directly in MySQL or PostgreSQL. JMQX manages a built-in database connection pool configured under `pool`. Your `query` must include a single `?` placeholder (bound to `username`) and return the expected password in the first column.

```sql title="SQL schema & sample row"
CREATE TABLE mqtt_user (
  username VARCHAR(128) PRIMARY KEY,
  password VARCHAR(255) NOT NULL
);

INSERT INTO mqtt_user (username, password) VALUES ('device-01', 'secret-pass');
```

```ini title="config/security-auth.yaml"
jmqx:
  auth:
    chain: mysql   # or postgresql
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

:::tip[Password Hash Formats & Database Security]
The MySQL and PostgreSQL providers support constant-time verification for `pbkdf2`, salted `sha256`, and `bcrypt` password hashes in addition to plaintext values, and return *not found* when no row matches so later providers in the chain can run. Always use a least-privilege read-only database account over a private network or TLS.
:::

## External HTTP Authentication & Chaining (`http`) {#auth-http}

Integrate with your existing IAM, OAuth gateway, or device registry using an HTTP webhook. Supports custom HTTP methods (`POST` / `PUT` / `GET`), headers, TLS, JSON templates (`${clientId}`, `${username}`, `${password}`), connection pooling, and rate limiting.

```ini title="config/security-auth.yaml"
jmqx:
  auth:
    # Order from fastest / highest-hit-rate source to external fallback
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
      rateLimitPerSecond: 0     # 0 disables rate limiting; tune to backend capacity
      requestTimeoutMs: 2000
      connectTimeoutMs: 1500
      pipelineCount: 2
```

Accepted HTTP response payloads (case-insensitive):

| Decision | Accepted Response Bodies | Next Step |
| --- | --- | --- |
| **Allow** | `{"allow":true}`, `allow`, or `true` | Accepts the connection. |
| **Not found** | `{"notFound":true}`, `{"not_found":true}`, `not_found`, or `notfound` | Continues to the next provider in the chain. |
| **Deny** | Any other response, timeout, network error, or rate-limit rejection | Rejects the connection immediately. |

:::note[Protecting Backends During Reconnect Storms]
When tens of thousands of devices power on or reconnect after a network blip, increase `jmqx.auth.cacheMillis` (for example, `60000`–`300000` ms), set `rateLimitPerSecond` on your HTTP auth backend, and add randomized jitter to device reconnect timers.
:::
