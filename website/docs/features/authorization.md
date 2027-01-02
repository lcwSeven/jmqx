---
sidebar_position: 5
title: "Authorization (ACL) & Blacklist"
description: "Enforce per-topic PUBLISH and SUBSCRIBE permissions with superuser rules, 500k-entry caching, per-channel ordered async ACL checks, file/redis/http backends, and cluster-synced blacklists."
---

JMQX enforces topic-level authorization (`PUBLISH` and `SUBSCRIBE`) after authentication, plus a cluster-synchronized **Blacklist** evaluated *before* authentication on `CONNECT`.

## Authorization Pipeline {#acl-pipeline}

```mermaid
flowchart LR
  OP["PUBLISH / SUBSCRIBE<br/>(clientId, username, topic, action)"] --> SU{"Superuser?"}
  SU -->|"Yes (and NOT $SYS / $share publish)"| ALLOW["ALLOW"]
  SU -->|"No (or reserved namespace)"| CACHE{"Caffeine Cache<br/>500,000 entries · 60s TTL<br/>key: (clientId, username, topic, action)"}
  CACHE -->|"Hit"| DEC["Cached Decision"]
  CACHE -->|"Miss"| SEQ["ChannelTaskSequencer<br/>(preserves PUBLISH ordering)"]
  SEQ --> BH{"Virtual-Thread Bulkhead<br/>512 concurrent · 4096 queue<br/>100ms timeout"}
  BH --> CHAIN["Ordered jmqx.acl.chain<br/>(file · redis · http)"]
  CHAIN -->|"No match"| DEF["jmqx.acl.defaultAllow<br/>(default: false -> DENY)"]
```

Key runtime behaviors:

- **Superuser bypass (with reserved-namespace guards)**: Superuser accounts bypass ACL lookups **except** for `$SYS/` and `$share/` publish attempts. Publishing to `$share/` is forbidden even for superusers; internal dashboard sessions (client ID prefix `admin-`) are scoped strictly to the dashboard `$SYS` feed.
- **In-memory ACL cache**: `CachedAclAuthorizer` stores up to **`500,000` entries** (W-TinyLFU eviction, TTL `jmqx.acl.cacheMillis`, default `60000` ms), keyed by `(clientId, username, topic, action)`.
- **Virtual-thread bulkhead**: Async checks run on `VirtualThreadBulkheadExecutor("jmqx-publish-acl", 512, 4096, 100L)`—max **`512` concurrent**, **`4096` queued**, **`100ms` timeout**.
- **Per-channel ordering preservation (`ChannelTaskSequencer`)**: When a `PUBLISH` misses the ACL cache and runs asynchronously, subsequent publishes on the same Netty channel queue behind it inside `ChannelTaskSequencer` so message `N+1` (cache hit) can never overtake message `N` (cache miss).
- **Default policy**: When no rule or provider matches, `jmqx.acl.defaultAllow` decides (`false` by default—fail closed). Note that leaving `jmqx.acl.chain: ""` disables ACL enforcement and allows all actions.
- **Will topic check during `CONNECT`**: JMQX also runs `PUBLISH` ACL evaluation on the client's Will topic during `CONNECT` (see [Retained & Will](./retained-and-will.md)).

## Supported Providers & Configuration {#providers}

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

### 1. File (`file`)

Reads rules from `jmqx.acl.file.path` (default `acl-rules.txt`) and evaluates them in **first-match-wins** order. Blank lines and `#` comments are ignored; `*` as a topic filter normalizes to `#`.

Format: `<allow|deny> <publish|subscribe|*> <username|*> <topicFilter>`

```text title="acl-rules.txt"
# Allow gateway user to publish telemetry and subscribe to commands
allow publish gateway-01 factory/line1/#
allow subscribe gateway-01 cmd/line1/+

# Deny everyone from publishing to $SYS
deny publish * $SYS/#

# Fallback deny
deny * * #
```

:::warning No `%c` / `%u` Placeholder Substitution in `file` ACL
`FileAclAuthorizer` matches the `username` column literally (or `*` for any user) and matches the topic filter with `TopicMatcher`. It does **not** substitute `%c` or `%u` placeholders in topic filters or usernames. Use `redis` or `http` when you need dynamic per-client or per-username topic rules.
:::

### 2. Redis (`redis`)

Issues a **single-RTT `MGET`** over a persistent Lettuce connection to evaluate a **6-key priority table** (first key present wins; empty/missing username maps to `anonymous`):

| Priority | Redis Key Pattern | Scope |
| --- | --- | --- |
| 1 | `{keyPrefix}:{action}:{username}:{topic}` | Exact action + user + topic |
| 2 | `{keyPrefix}:{action}:{username}:*` | Exact action + user + any topic |
| 3 | `{keyPrefix}:{action}:*:{topic}` | Exact action + any user + exact topic |
| 4 | `{keyPrefix}:{action}:*:*` | Exact action + any user + any topic |
| 5 | `{keyPrefix}:*:{username}:{topic}` | Any action + exact user + exact topic |
| 6 | `{keyPrefix}:*:*:*` | Global fallback |

Accepted values (case-insensitive): `allow`, `true`, `1` → **ALLOW**; `deny`, `false`, `0` → **DENY**. A Redis error returns *not found* (falls through to the next provider or `defaultAllow`).

### 3. HTTP Webhook (`http`)

Calls an external policy endpoint via HTTP POST using `jmqx.acl.http.bodyTemplate`. Supported template placeholders:

- `${clientId}` — MQTT client identifier
- `${username}` — authenticated username
- `${topic}` — target topic (publish topic or subscription filter)
- `${action}` — `publish` or `subscribe`

## Cluster-Synced Blacklist (`/api/v1/blacklist`) {#blacklist}

The blacklist blocks abusive `clientId` values or source IP addresses **before Authentication** on `CONNECT` and synchronizes across the cluster through the Core quorum.

Manage blacklist entries through the Admin API (`/api/v1/blacklist`):

```bash
# List active blacklist entries
curl -u "admin:$ADMIN_PASSWORD" \
  http://127.0.0.1:18081/api/v1/blacklist

# Block a clientId (type defaults to "clientId"; also supports "ip")
curl -X POST -u "admin:$ADMIN_PASSWORD" \
  -H "Content-Type: application/json" \
  -d '{"type":"clientId","value":"rogue-device-9"}' \
  http://127.0.0.1:18081/api/v1/blacklist

# Remove an entry by type and value
curl -X DELETE -u "admin:$ADMIN_PASSWORD" \
  http://127.0.0.1:18081/api/v1/blacklist/clientId/rogue-device-9
```

:::tip Port & TLS Note
Port `18081` is the default `jmqx.admin.panel.port` bound to loopback. See [Observability & Console](../deployment-and-ops/observability-and-console.md) for authentication and TLS setup.
:::

## Metrics & Operational Gotchas {#gotchas}

Track ACL decisions via Prometheus:

- `jmqx_security_acl_allow` — permitted `PUBLISH` / `SUBSCRIBE` checks
- `jmqx_security_acl_deny` — denied checks

Operational gotchas:

1. **First-start admin state store precedence**: Just like [Authentication](./authentication.md#gotchas), `jmqx.acl.chain` and backend settings are imported from YAML/`-D` **only on the very first start** when `data/admin-state-rocksdb` is empty. Subsequent restarts load the persisted admin state store.
2. **Fail-fast unknown provider**: Any unrecognized provider name in `jmqx.acl.chain` throws `IllegalArgumentException` and fails startup—it never silently falls back to `allow_all`.
3. **Cache TTL vs revocation speed**: With `cacheMillis: 60000`, rule changes in `file`, `redis`, or `http` take up to 60 seconds to reflect for cached `(clientId, username, topic, action)` tuples. Use the blacklist or kick a session when immediate cutoff is required.
4. **Keep `defaultAllow: false`**: Setting `defaultAllow: true` turns any typo in a provider rule—or an unreachable Redis backend—into open access.

**Related docs:** [Authentication](./authentication.md) · [Retained & Will](./retained-and-will.md) · [Rate Limiting & Flow Control](./rate-limiting-and-flow-control.md) · [Observability & Console](../deployment-and-ops/observability-and-console.md) · [Failure Drills](../deployment-and-ops/failure-drills.md)
