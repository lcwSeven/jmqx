---
sidebar_position: 3
title: "Release History & Upgrade Guide"
description: "JMQX release history (v1.0.0–v1.2.0), breaking-change checklists, password hash migration, and zero-downtime rolling-upgrade runbook using /api/v2/node/drain."
---

This page tracks JMQX releases, highlights every breaking or behavior change between major/minor versions, and provides a safe, step-by-step rolling-upgrade runbook for single-node and Core/Replicant clusters.

## 1. Release History & When to Upgrade {#release-history}

| Version | Highlights | Upgrade Guidance |
| --- | --- | --- |
| **`v1.2.0`** *(2027-01-02)* | Zero-dependency `jmqx-spi` extension module + `examples/spi-plugin-demo`; official production Helm OCI chart (`oci://ghcr.io/lcwseven/charts/jmqx`); OpenAPI 3.0.3 spec (`docs/openapi.yaml` / `/api`); JMH `jmqx-bench` microbenchmarks; Docker Compose stacks; multi-arch container publishing (`linux/amd64`, `linux/arm64`). | **Drop-in upgrade** from `v1.1.0`. Recommended for all clusters wanting Helm OCI deployment, OpenAPI specs, or custom SPI plugins. |
| **`v1.1.0`** *(2027-01-02)* | Admin console session-token auth, login lockout, CSRF, TLS, and loopback default bind; `/api/v1/internal/*` authentication; MQTT 5.0 conformance & session takeover fixes; shutdown SIGSEGV fix; `publish.noLocalEnabled` default flipped to `false`; MQTT 3.1.1 7-day session expiry; `$SYS/` wildcard isolation; non-root Docker uid `1000`; `87 MB` glibc-only fat JAR. | **Contains breaking & security defaults** vs `v1.0.0`. Review the full checklist in Section 2 before upgrading. |
| **`v1.0.0`** *(Initial)* | MQTT / MQTTS / WS / WSS access, sessions, subscriptions, routing, RocksDB retained store, pluggable Auth/ACL (`allow_all`/`http`/`file`/`redis`/`db`), and basic Kafka/RocketMQ/MySQL bridges. | Baseline milestone; upgrade directly to `v1.2.0` applying all `v1.0.0 → v1.1.0` notes. |

:::note[Post-`1.2.0` Enhancements on `main`]
Recent unreleased changes include **compacted CRC32-verified Raft snapshots** (re-enabling `jmqx.cluster.raft.snapshotIntervalSecs: 1800` with `jmqx_cluster_raft_snapshot_*` gauges), MQTT 3.1.1 empty `clientId` server assignment (`jmqx-<uuid>`), omitting default `RECEIVE_MAXIMUM` (`65535`) from MQTT 5.0 `CONNACK` for Eclipse Paho v5 `1.2.5` compatibility, and automated third-party MQTT + Testcontainers CI suites.
:::

## 2. Breaking & Behavior Changes Checklists {#breaking-changes}

### `v1.0.0 → v1.1.0` Breaking & Behavior Changes

Read every item below before upgrading any `v1.0.0` node (or skipping directly from `v1.0.0` to `v1.2.0`):

1. **Random first-start console password**: On first start with no custom password (or still set to `public`), JMQX generates a random password, logs it **once** at `WARN`, and persists it in the admin state store. `-Djmqx.admin.auth.password` takes effect **only on first start**; for existing data directories, change it in the console.
2. **Loopback default bind for port `18081`**: `jmqx.admin.panel.host` now defaults to `127.0.0.1` (previously `0.0.0.0`). Official Docker images and Kubernetes manifests set `0.0.0.0` explicitly; change the password and enable `jmqx.admin.panel.tls.enabled: true` before exposing `18081` externally.
3. **Session-token console login, lockout & CSRF**: `POST /api/v1/admin/login` exchanges credentials for an opaque `Authorization: Bearer` token (30 min idle / 12 h absolute; password change revokes **all** sessions). Repeated failures trigger per-IP HTTP `429` lockout (Basic Auth guesses count too). Non-GET admin requests must be same-origin and carry JSON (cross-site form posts return HTTP `403`).
4. **`/api/v1/internal/*` now requires auth**: Anonymous calls are rejected. Nodes authenticate with either admin HTTP Basic credentials or the shared secret `jmqx.admin.panel.internalToken` via header `X-Jmqx-Internal-Token`. If you change the admin password in the console, update node reporter configs or switch to `internalToken` to avoid `401` loops triggering per-IP lockout.
5. **`jmqx.broker.publish.noLocalEnabled` flipped `true → false`**: Clients now receive their own publications per standard MQTT behavior. MQTT 5.0 `No Local (NL=1)` subscriptions continue to suppress loopback; set `noLocalEnabled: true` explicitly only if your application relied on the old global suppression.
6. **MQTT 3.1.1 persistent session expiry**: `cleanSession=0` sessions now expire after **7 days** by default (`jmqx.broker.session.persistentExpirySeconds: 604800`; set `0` for never expire). MQTT 5.0 sessions continue to follow their own `Session Expiry Interval`.
7. **`$SYS/` wildcard isolation (MQTT-4.7.2-1)**: Root `#` and `+` subscriptions no longer match `$SYS/...` topics; explicit filters such as `$SYS/#` remain supported. Clients (including superusers) can no longer publish to `$SYS/` or `$share/`.
8. **Docker runs as uid `1000` (`jmqx`)**: Bind-mounted host directories must be owned by uid `1000` (`chown -R 1000:1000 <data-dir>`), and Kubernetes volumes require `fsGroup: 1000` (set automatically in the bundled Helm chart and manifests).
9. **Fat JAR shrunk from `146 MB` to `87 MB` (glibc only)**: RocksDB native libraries for Alpine/`musl`, `ppc64le`, `s390x`, `riscv64`, and 32-bit platforms were removed (as was the unused QUIC native library). Supported runtimes are glibc Linux (`amd64`/`arm64`), macOS, and Windows; build from source for Alpine.
10. **Sample credential/ACL files removed or cleaned**: Root `auth-users.txt` was deleted, and `acl-rules.txt` is now an empty template without the old permissive trailing `allow * * #` line.
11. **JDBC / Redis password hash formats**: External auth providers now support self-describing hashes so rows can migrate incrementally: `pbkdf2-sha256$<iterations>$<salt>$<hex>` (recommended), `sha256$<salt>$<hex>`, `sha512$<salt>$<hex>`, `sha1$<salt>$<hex>`, and bcrypt (`$2a$` / `$2b$` / `$2y$`). Plaintext remains supported and is compared in constant time.
12. **Raft snapshots across versions**: In `v1.1.0`, periodic Raft snapshots were disabled (`snapshotIntervalSecs: 0`) to prevent log truncation from empty snapshots. On current `main`, compacted CRC32-verified snapshots (`jmqx-metadata-snapshot.bin`) are implemented and enabled at `snapshotIntervalSecs: 1800`.

:::warning[Check `jmqx.auth.chain` / `jmqx.acl.chain` Before Starting]
Since `v1.1.0`, unknown provider types in `jmqx.auth.chain` or `jmqx.acl.chain` fail startup immediately instead of being skipped silently. Verify your security YAML files before rolling production nodes.
:::

### `v1.1.0 → v1.2.0` Upgrade Notes

`v1.2.0` is **drop-in compatible** with `v1.1.0` configuration and RocksDB data directories:

- **SPI Plugins (`jmqx-spi`)**: Extend JMQX with `BrokerLifecycleHook`, `MessageBridgePlugin`, or `RuleSinkPlugin` via `META-INF/services/` (see [SPI Plugins](../features/spi-plugins.md) and `examples/spi-plugin-demo`).
- **Official Helm OCI Chart**: Deploy and upgrade on Kubernetes via `oci://ghcr.io/lcwseven/charts/jmqx` (version `1.2.0`), preconfigured with `fsGroup: 1000`, `RuntimeDefault` seccomp, ZGC + Compact Object Headers, and `preStop` draining. See [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md).
- **OpenAPI 3.0.3 & JMH**: Explore `/api` (`docs/openapi.yaml`) for complete REST contracts, and use `jmqx-bench` (`BrokerHotPathBenchmark`) for hot-path regression checks.
- **Multi-Arch Images**: Container images on `ghcr.io/lcwseven/jmqx` now publish both `linux/amd64` and `linux/arm64`.

## 3. Safe Cluster Rolling-Upgrade Procedure {#rolling-upgrade}

To upgrade a Core + Replicant cluster with zero downtime and avoid reconnect storms, always upgrade in strict order: **Replicants first → Core followers one by one → Core leader last**.

```mermaid
flowchart LR
  A["Pre-flight Check (backup, uid 1000, quorum)"] --> B["1. Drain & Upgrade Replicants (one batch at a time)"]
  B --> C["2. Drain & Upgrade Core Followers (one by one)"]
  C --> D["3. Drain & Upgrade Core Leader (triggers election)"]
  D --> E["Verify /readyz, /api/v2/cluster/members & /metrics"]
```

### Step-by-Step Runnable Runbook

#### 0. Pre-flight (mandatory when upgrading from `v1.0.0`)

```bash title="Verify volume ownership and inspect cluster leader"
# On Docker bind-mounted hosts upgrading from v1.0.0:
chown -R 1000:1000 /srv/jmqx/data

# Check current cluster members and identify Core leader vs followers
curl -fsS -u "admin:<password>" \
  "http://<core-node>:18081/api/v2/cluster/members" | jq .
```

#### 1. Drain a target node (`Replicant` first, then each `Core` follower, `Core` leader last)

```bash title="Trigger graceful drain (HTTP 503 on /readyz + MQTT 5.0 DISCONNECT 0x8B)"
curl -fsS -X POST -u "admin:<password>" \
  -H "Content-Type: application/json" \
  -d '{"ratePerSecond": 500}' \
  "http://<target-node>:18081/api/v2/node/drain" | jq .
```

Expected response shape:

```json
{
  "draining": true,
  "initialSessions": 4200,
  "remainingSessions": 4200,
  "startedAtMs": 1767360000000,
  "completedAtMs": 0
}
```

#### 2. Wait for drain completion & confirm `/readyz` is `503`

```bash title="Poll drain status and readiness probe"
# Confirm load balancer stops routing new connections (expect HTTP 503)
curl -o /dev/null -s -w "%{http_code}\n" "http://<target-node>:18081/readyz"

# Poll until remainingSessions reaches 0 and completedAtMs > 0
curl -fsS -u "admin:<password>" \
  "http://<target-node>:18081/api/v2/node/drain" | jq .
```

#### 3. Stop, upgrade binary/image, restart, and verify health

```bash title="Verify upgraded node rejoined cleanly before moving to next node"
# After restarting the node with v1.2.0:
curl -fsS "http://<target-node>:18081/readyz"
curl -fsS -u "admin:<password>" \
  "http://<target-node>:18081/api/v2/status" | jq .
```

Repeat steps 1–3 for the remaining Replicants, then each Core follower, and finally the Core leader (draining and restarting the leader causes surviving Core nodes to elect a new leader automatically).

## 4. Key Upgrade Parameters & Observability Metrics {#upgrade-metrics}

| Parameter / Metric | Default / Type | Role During Upgrade |
| --- | --- | --- |
| `jmqx.admin.panel.internalToken` | `""` | Shared secret header (`X-Jmqx-Internal-Token`) recommended for node-to-node `/api/v1/internal/*` reporting. |
| `jmqx.admin.panel.session.idleTimeoutSeconds` / `absoluteTimeoutSeconds` | `1800` / `43200` | Session-token expiration windows; restart clears in-memory tokens (console users sign in again). |
| `jmqx.admin.panel.login.maxFailures` / `baseLockSeconds` / `maxLockSeconds` | `5` / `30` / `600` | Per-source-IP brute-force lockout (`windowSeconds: 60`). |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` (`0` in `v1.1.0`) | Periodic compacted Raft snapshot interval (`0` disables snapshots). |
| `jmqx_node_draining` | Gauge | Transitions `0 → 1` when `POST /api/v2/node/drain` starts. |
| `jmqx_connections_active` | Gauge | Watch this fall smoothly toward `0` at `ratePerSecond`. |
| `jmqx_cluster_members_active` | Gauge | Verify membership recovers to full cluster count after each node restarts. |
| `jmqx_cluster_raft_snapshot_save_failure` | Gauge | Must stay `0`; alert on any non-zero increment. |
| `jmqx_storage_rocksdb_write_failures` | Gauge | Must remain `0` before and after upgrade. |

## 5. Rollback Considerations & Operational Gotchas {#rollback}

- **Do not upgrade Core nodes simultaneously**: Stopping two nodes of a 3-Core cluster breaks Raft quorum. Always wait until `/readyz` returns `200` and `jmqx_cluster_members_active` recovers before draining the next Core node.
- **Avoid `401` lockout loops after changing the admin password**: Old node reporters using HTTP Basic with the previous password receive `401` and count toward the per-IP `429` lockout. Prefer `jmqx.admin.panel.internalToken` for cluster reporting.
- **Console tokens reset on restart**: Session tokens live in memory only; every restart logs console users out without affecting connected MQTT devices.
- **Raft snapshot downgrade caution**: If you enable compacted Raft snapshots (`snapshotIntervalSecs > 0`) on newer builds, do not roll a node straight back to `v1.1.0` without wiping/re-syncing that node's `data/raft-metadata` directory, because `v1.1.0` refuses Raft snapshot loading.
- **Graceful shutdown safety**: Starting in `v1.1.0`, `ShutdownCoordinator` stops network endpoints and awaits EventLoop termination **before** closing RocksDB, eliminating JVM `SIGSEGV` crashes under active traffic on `SIGTERM`.
