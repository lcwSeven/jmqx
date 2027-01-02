---
sidebar_position: 2
title: "Authorization (ACL) & Blacklist"
description: "Control which topics each client can PUBLISH or SUBSCRIBE to using local rule files, Redis, or HTTP webhooks. Combine cache TTL tuning with the cluster-wide Blacklist to revoke compromised devices instantly."
---

Control which topics each client can PUBLISH or SUBSCRIBE to using local rule files, Redis, or HTTP webhooks. Combine cache TTL tuning with the cluster-wide Blacklist to revoke compromised devices instantly.

## ACL Evaluation & Cache TTL Tuning {#acl-pipeline}

Every MQTT `PUBLISH` and `SUBSCRIBE` operation is evaluated as follows:

- **Ordered chain & fallback**: Providers listed in `jmqx.acl.chain` run in order, stopping on the first *allow* or *deny*. If every provider returns *not found*, `jmqx.acl.defaultAllow` decides (default `false`, following least privilege). Leaving `jmqx.acl.chain` empty (`""`) allows all publish and subscribe operations.
- **Superuser bypass**: Sessions marked `superuser=true` in the built-in user store or admin login bypass ACL checks directly.
- **In-memory cache & concurrency protection**: Decisions are cached in memory by default (up to `500,000` entries, TTL set by `jmqx.acl.cacheMillis`, default `60000` ms). Cache misses run asynchronously with bounded concurrency (default max `512`) while preserving per-client publish ordering.

| Workload | Suggested `cacheMillis` | Trade-off |
| --- | --- | --- |
| General production | `60000` (default) | Balanced freshness and low external backend load. |
| Frequently changing permissions | `5000` – `15000` | Faster revocation at the cost of higher Redis / HTTP query volume. |
| Mostly static device fleets | `300000` or higher | Maximizes cache hit rate for high-throughput publishing. |

## Local Rule File (`file`) {#acl-file}

Best when rules are stable and managed alongside your deployment config, with zero external dependencies. Set the path via `jmqx.acl.file.path` (default `acl-rules.txt`). Rules are evaluated from top to bottom; the **first matching rule wins**.

Each line uses the format `   `. Lines starting with `#` are comments. Topic filters support MQTT wildcards `+` (single level) and `#` (multi-level); a topic filter of `*` is treated as `#`.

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
# Allow device-01 to publish its own telemetry
allow publish device-01 sensors/device-01/#
# Allow backend service to subscribe to all sensors' data topics
allow subscribe backend sensors/+/data
# Deny regular clients from publishing to system topics
deny publish * $SYS/#
# Allow all clients to subscribe under public/
allow subscribe * public/#
# Allow gateway-01 to publish and subscribe on all topics
allow * gateway-01 #
```

:::warning[Note on Topic Placeholders (`%c` and `%u`)]
In MQTT ACL patterns, `%c` (for `clientId`) and `%u` (for `username`) are commonly used to isolate per-device topics such as `devices/%c/telemetry` or `users/%u/#`. **JMQX's built-in `acl-rules.txt` matcher currently evaluates literal topic filters with `+` / `#` wildcards and does not dynamically expand `%c` or `%u`.** For dynamic per-client or per-user topic isolation, use **Redis ACL** or the **HTTP ACL webhook** (which receives `${clientId}` and `${username}` in the request payload).
:::

## Redis ACL (`redis`) {#acl-redis}

Ideal for large fleets whose topic permissions change dynamically. For each check, JMQX fetches all 6 candidate rule keys in a **single network round trip** to keep latency low. Rules are evaluated in fixed precedence order from most specific to fallback. Accepted values (case-insensitive) are `allow` / `true` / `1` to permit and `deny` / `false` / `0` to deny. Missing usernames default to `anonymous`.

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

| Priority | Redis Key Pattern | Description |
| --- | --- | --- |
| 1 | `{prefix}:{action}:{username}:{topic}` | Most specific: exact action + user + topic |
| 2 | `{prefix}:{action}:{username}:*` | Exact action + user + all topics |
| 3 | `{prefix}:{action}:*:{topic}` | Exact action + all users + exact topic |
| 4 | `{prefix}:{action}:*:*` | Global rule for a specific action |
| 5 | `{prefix}:*:{username}:{topic}` | All actions + user + topic |
| 6 | `{prefix}:*:*:*` | Global fallback rule |

```bash title="Redis CLI example"
# Allow device-01 to publish to sensors/room1/data
SET jmqx:acl:publish:device-01:sensors/room1/data allow
# Deny device-01 from subscribing to any topic
SET jmqx:acl:subscribe:device-01:* deny
# Globally allow subscribing to public/status
SET jmqx:acl:subscribe:*:public/status allow
```

## HTTP ACL Configuration (`http`) {#acl-http}

Use an HTTP webhook for custom authorization logic such as multi-tenant isolation, device ownership checks, or dynamic `%c` / `%u` topic policies. JMQX sends a `POST` JSON request with template variables `${clientId}`, `${username}`, `${topic}`, and `${action}` (`publish` or `subscribe`).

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

Accepted HTTP response payloads (case-insensitive):

- **Allow**: `{"allow":true}`, `allow`, or `true`
- **Deny**: `{"allow":false}`, `deny`, or `false`
- **Not found**: Any other response, network error, or timeout; continues to the next provider or falls back to `defaultAllow`.

## Blacklist & Cluster-Wide Blocking {#acl-blacklist}

Block misbehaving, compromised, or decommissioned devices immediately by exact `clientId` or client `ip`. Every change is **synchronized automatically across all cluster nodes**, disconnects matching online sessions right away, and rejects new connection attempts.

Manage entries in the admin console's **Blacklist** page or automate blocking via the REST API:

```bash title="bash (Blacklist API examples)"
# 1. List current blacklist entries
# The admin API requires authentication (HTTP Basic or a Bearer token from the login endpoint); ADMIN_PASSWORD is the admin password
curl -s -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist

# 2. Block by clientId (type accepts "clientId" or "ip")
curl -X POST -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \
  -H "Content-Type: application/json" \
  -d '{"type":"clientId","value":"rogue-device-01"}'

# 3. Block by client IP
curl -X POST -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \
  -H "Content-Type: application/json" \
  -d '{"type":"ip","value":"203.0.113.42"}'

# 4. Remove a blacklist entry (/api/v1/blacklist/{type}/{value})
curl -X DELETE -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist/clientId/rogue-device-01
```

:::note[Note]
Include your admin console authentication credentials when calling these endpoints (confirm your host, port, and auth settings in your deployment config). Blacklist rules use exact matching; to block IP ranges/CIDRs, enforce them at your load balancer or firewall.
:::
