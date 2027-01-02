---
sidebar_position: 4
title: "Admin Console & Security Architecture"
description: "Configure, secure, and operate the embedded JMQX admin console, including session tokens, brute-force lockout, CSRF guards, TLS, centralized cluster reporting, and dashboard walkthroughs."
---

The embedded JMQX admin console runs inside every `jmqx-app` process on port `18081` (served under `/admin/`). It provides live cluster visibility, client and session inspection, SQL rule management, dynamic authentication/ACL administration, live log tracing, and graceful node drain controls without requiring a separate management deployment.

## 1. Access & Security Architecture {#console-security}

By default, the console binds strictly to `127.0.0.1:18081` because TLS is disabled out of the box. In containerized and Kubernetes deployments, the manifests explicitly bind `0.0.0.0` behind cluster-internal networking—whenever you expose the console beyond loopback, enable HTTPS and restrict access to a trusted management VLAN or VPN.

```mermaid
flowchart LR
  Browser["Operator Browser"] -->|"HTTPS :18081/admin/"| TLS["TLS + Host Guard"]
  TLS --> CSRF["CSRF Guard (Sec-Fetch-Site / Origin / Content-Type)"]
  CSRF --> Auth["Auth Layer (AdminConsoleAuth)"]
  Auth -->|"POST /api/v1/admin/login"| Login["LoginThrottle (5 fails / 60s)"]
  Login -->|"200 Bearer Token"| Sess["AdminSessionStore (In-Memory, max 100)"]
  Rep["Peer Node Reporters"] -->|"X-Jmqx-Internal-Token or Basic"| Internal["/api/v1/internal/*"]
  Sess --> Store["RocksDB Admin State (data/admin-state-rocksdb)"]
  Internal --> Store
```

### Default Authentication & First-Start Password

On the **very first start** against an empty `data/admin-state-rocksdb` directory, JMQX checks `jmqx.admin.auth.password`:

- If left at the well-known factory value `public` (from `config/admin.yaml`), `BrokerControlPlaneBootstrap` replaces it with a **256-bit cryptographically random hex token** and logs it **once** at `WARN` level:

```text
WARN  JMQX admin console: generated initial password for user 'admin': <64-hex-chars>  (change it in the console, or set -Djmqx.admin.auth.password to choose your own)
```

- To supply your own initial password during automated provisioning, pass `-Djmqx.admin.auth.password=<secret>` (or set `jmqx.admin.auth.password` in `config/admin.yaml`) **before the first start**.
- Once persisted to `data/admin-state-rocksdb`, the stored password always wins—changing the YAML file or JVM property on later restarts has **no effect**.

### Session Tokens, Lockout, CSRF, Body Limit & TLS

Every control-plane safeguard in `config/admin.yaml` maps directly to `AdminPanelServer`, `AdminConsoleAuth`, and `LoginThrottle`:

| Control | Configuration Key | Default | Behavior |
| --- | --- | --- | --- |
| Bind address & port | `jmqx.admin.panel.host` / `port` | `127.0.0.1` / `18081` | Loopback-only by default. Console URL is `http://127.0.0.1:18081/admin/`. |
| Console base path | `jmqx.admin.panel.basePath` | `/admin` | Requests to `/` redirect to `<basePath>/`. |
| Session idle timeout | `jmqx.admin.panel.session.idleTimeoutSeconds` | `1800` | Sliding idle TTL (30 min). Tokens live in memory only—restarting the node logs everyone out. |
| Session absolute timeout | `jmqx.admin.panel.session.absoluteTimeoutSeconds` | `43200` | Hard lifetime cap (12 h) regardless of activity. |
| Concurrent sessions | `jmqx.admin.panel.session.maxSessions` | `100` | Upper bound on active opaque `Bearer` tokens held in memory. |
| Password rotation | `PUT /api/v1/admin/password` | Enabled | Updates persisted password and **immediately revokes every active session token**. |
| Brute-force lockout | `jmqx.admin.panel.login.maxFailures` / `windowSeconds` | `5` / `60` | Counts failures per client IP (including HTTP Basic and password-change checks) plus a global guard against distributed spraying. |
| Lockout backoff | `jmqx.admin.panel.login.baseLockSeconds` / `maxLockSeconds` | `30` / `600` | Returns HTTP `429` with `Retry-After` header starting at `30s`, doubling per additional failure up to `600s`. A successful login resets the IP's record. |
| CSRF protection | Built-in (`AdminConsoleAuth.isCrossSiteRequest`) | Always on | Non-`GET`/`HEAD`/`OPTIONS` API calls fail with HTTP `403` when `Sec-Fetch-Site` is cross-site, `Origin` mismatches `Host`, or `Content-Type` is form/multipart/`text/plain`. Use `application/json`. |
| Request body limit | `jmqx.admin.panel.maxRequestBodyBytes` | `1048576` (1 MiB) | Oversized payloads are rejected with HTTP `413` and `Connection: close`. |
| Console TLS | `jmqx.admin.panel.tls.enabled` | `false` | Enables native HTTPS on port `18081` using PEM files (`certChainFile`, `privateKeyFile`, `privateKeyPassword`). |

:::info[Dashboard Live-Data Token]
When an operator logs in, the console browser receives an opaque `Authorization: Bearer` session token rather than storing the admin password. The live MQTT-over-WebSocket telemetry stream also uses a separate per-process random `dashboardToken`—your admin password is never transmitted over MQTT or WebSocket listeners.
:::

### Logging In via REST API (`curl`)

Exchange credentials for a `Bearer` token before calling management endpoints from automation scripts:

```bash
export ADMIN_URL="http://127.0.0.1:18081"
export ADMIN_PASSWORD="<your-admin-password>"

TOKEN=$(curl -sf -X POST "$ADMIN_URL/api/v1/admin/login" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"admin\",\"password\":\"$ADMIN_PASSWORD\"}" \
  | jq -r '.token')

curl -sf "$ADMIN_URL/api/v2/status" \
  -H "Authorization: Bearer $TOKEN" | jq
```

You can also pass HTTP Basic (`-u "admin:$ADMIN_PASSWORD"`) for scripts, but failed Basic attempts count against the same per-IP lockout threshold as interactive logins.

### Enabling Console HTTPS

Turn on TLS whenever the admin port is reachable from other machines or load balancers (see [TLS & Load Balancing](./tls-and-load-balancing.md) for certificate management):

```yaml title="config/admin.yaml"
jmqx:
  admin:
    panel:
      host: 0.0.0.0
      port: 18081
      tls:
        enabled: true
        certChainFile: /etc/jmqx/certs/fullchain.pem
        privateKeyFile: /etc/jmqx/certs/privkey.pem
        privateKeyPassword: ""
```

## 2. Centralized Cluster Overview Setup {#centralized-overview}

By default (`jmqx.admin.enabled: false`), each node serves only its local state. To aggregate client sessions, node metrics, and security pipeline counters from an entire Core + Replicant cluster into a single console view, designate one receiver node (for example, `http://10.0.0.10:18081`) and configure every node to report into it.

```yaml title="config/admin.yaml (reporter nodes)"
jmqx:
  admin:
    enabled: true
    url: http://10.0.0.10:18081
    clusterId: prod-iot
    nodeIp: "" # Optional fixed IP; empty auto-detects.
    http:
      connectTimeoutMs: 1500
      requestTimeoutMs: 3000
    metrics:
      intervalMs: 5000
    dashboard:
      publishIntervalMs: 2000
    panel:
      # Shared secret accepted by /api/v1/internal/* via X-Jmqx-Internal-Token.
      # Blank disables token access; admin credentials are always accepted.
      internalToken: "${JMQX_ADMIN_INTERNAL_TOKEN}"
```

### Reporting Authentication (`internalToken` vs Admin Credentials)

The `/api/v1/internal/*` ingestion endpoints on the receiver accept **two** authentication mechanisms (checked in constant time):

1. **`X-Jmqx-Internal-Token` header** — matched against `jmqx.admin.panel.internalToken`. When configured with a strong shared secret, external or custom node-to-node reporters can push metrics without holding the super-admin password.
2. **HTTP Basic admin credentials** — used automatically by the built-in `HttpAdminReporter` (`username`/`password` from `adminAuthRuntime.current()`).

:::warning[Critical Configuration Gotchas]
1. **Auth/ACL chains are imported from YAML on first start only.** When `data/admin-state-rocksdb` does not yet contain a security config for `clusterId`, JMQX imports your initial YAML security settings into RocksDB (`AdminPanelServer` constructor). On every subsequent restart, **`data/admin-state-rocksdb` is authoritative**—editing `authentication` or `authorization` YAML files afterward will be ignored until you update them through the Admin Console / REST API (see [Authentication](../features/authentication.md) and [Authorization](../features/authorization.md)) or reset the state store.
2. **Admin password rotation affects node-to-node reporting.** Because the built-in `HttpAdminReporter` authenticates with the node's own admin credentials, rotating the admin password on the central receiver causes peer nodes still carrying the old password to receive HTTP `401` on `/api/v1/internal/nodes/<nodeId>/metrics`. Update the reporting nodes' credentials in sync—or configure `jmqx.admin.panel.internalToken` and send `X-Jmqx-Internal-Token` for internal reporting callers.
:::

## 3. Console Walkthrough {#console-walkthrough}

All console views interact with the same `/api/v1/*` and `/api/v2/*` REST endpoints documented in the interactive [REST API Explorer](/api).

### Cluster Overview

Displays active connections, persistent sessions, cluster members, inbound/outbound byte rates, authentication/ACL pipeline counters, and live topology health across Core and Replicant nodes.

![JMQX Cluster Overview](/img/console/overview.png)

### SQL Rule Engine

Create, edit, test, enable, or delete SQL rules without restarting the broker. Changes replicate across the cluster and persist in RocksDB. Invalid SQL returns HTTP `400` without disrupting already-running rules—see [SQL Rule Engine](../features/rule-engine.md) and [SPI Plugins](../features/spi-plugins.md) for custom sinks.

![SQL Rule Engine](/img/console/rules.png)

### Live Log Tracing

Start bounded, real-time packet and event traces filtered by `clientid`, `topic`, `ip_address`, or `username` without enabling global debug logging. Inspect matched payloads inline, filter by event type, or export trace logs as plain text. See [Observability & Live Tracing](./observability-and-tracing.md#live-tracing) for the full `/api/v2/traces` automation workflow.

![Live Log Tracing](/img/console/traces.png)

### Node Operations & Graceful Drain

Monitor JVM heap usage, active connections, draining state, and cluster membership. Trigger rate-limited graceful node drains before rolling restarts or maintenance windows so `/readyz` flips to `503` and MQTT 5.0 clients receive `DISCONNECT 0x8B` (`Server Shutting Down`). See [Failure Drills](./failure-drills.md#drill-4) for the full SOP.

![Node Operations and Graceful Drain](/img/console/node-ops.png)

## 4. Verification Checklist {#console-verification}

Verify a newly hardened console before handing it over to operations:

```bash
# 1. Confirm probes work without exposing admin credentials
curl -sf http://127.0.0.1:18081/healthz
curl -sf http://127.0.0.1:18081/readyz

# 2. Confirm unauthenticated API calls are rejected (401)
curl -s -o /dev/null -w "%{http_code}\n" http://127.0.0.1:18081/api/v2/status

# 3. Confirm oversized bodies are rejected (413)
head -c 1100000 /dev/zero | curl -s -o /dev/null -w "%{http_code}\n" \
  -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  --data-binary @- http://127.0.0.1:18081/api/v2/rules
```

Expected results: `/healthz` returns `{"status":"UP"}`, `/readyz` returns `{"status":"READY"}`, unauthenticated `/api/v2/status` returns `401`, and the 1.1 MB payload returns `413`.

## 5. Production Hardening Tips {#console-hardening}

- **Terminate TLS directly or via an internal ingress**: Keep `jmqx.admin.panel.tls.enabled: true` when operators connect over a corporate network, and configure `host: 127.0.0.1` when a sidecar reverse proxy terminates TLS locally.
- **Keep `/metrics` and `/api/v1/*` segmented**: Scrape `/metrics` from your monitoring namespace while restricting `/admin/` and `/api/v1/*` to operator VPN CIDRs.
- **Plan password changes as a coordinated rollout**: Whenever rotating the super-admin password, notify operators (all existing `Bearer` sessions are revoked immediately) and update peer reporting credentials so centralized dashboards keep updating.
- **Back up `data/admin-state-rocksdb`**: This store holds persisted admin credentials, dynamic Auth/ACL chains, blacklists, and cluster configuration. Back it up alongside your Raft metadata and rule store (see [Configuration Reference](../best-practices/configuration-reference.md) and [Kubernetes & Helm](./kubernetes-and-helm.md)).
