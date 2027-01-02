---
sidebar_position: 6
title: "Cluster Failure Drills & Troubleshooting Handbook"
description: "Four executable production failure drill SOPs (leader crash, Core catch-up, Replicant partition, graceful drain) plus a 15-item symptom and MQTT error-code troubleshooting matrix."
---

Run these four standard operating procedures (SOPs) in staging before go-live and after major infrastructure upgrades. Every drill lists prerequisites, exact commands, expected logs/metrics, and pass criteria. See [Cluster Deployment](./cluster-deployment.md), [Kubernetes & Helm](./kubernetes-and-helm.md), and [Observability & Live Tracing](./observability-and-tracing.md) for prerequisite topology and metrics setup.

## 1. Drill Overview {#drill-overview}

```mermaid
flowchart LR
  D1["Drill 1: Core Leader Crash (electionTimeoutMs=1000ms)"] --> D2["Drill 2: Core Offline Restart (Raft Snapshot Load)"]
  D2 --> D3["Drill 3: Replicant Partition (15s Cleanup Threshold)"]
  D3 --> D4["Drill 4: Graceful Drain (DISCONNECT 0x8B + /readyz 503)"]
```

Export common shell variables before running the drills:

```bash
export CORE1="10.0.0.11"
export CORE2="10.0.0.12"
export CORE3="10.0.0.13"
export REP1="10.0.0.21"
export ADMIN_PASSWORD="<your-admin-password>"
export TOKEN=$(curl -sf -X POST "http://$CORE1:18081/api/v1/admin/login" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"admin\",\"password\":\"$ADMIN_PASSWORD\"}" | jq -r '.token')
```

## 2. Four Executable Failure Drill SOPs {#drill-sops}

### Drill 1: Core Leader Crash & Automatic Multi-Raft Election {#drill-1}

**Objective**: Verify that losing one Core node (including the current Multi-Raft Leader) triggers automatic re-election within `electionTimeoutMs` (default `1000ms`) with zero interruption to metadata writes.

**Prerequisites**:
- Healthy 3 Core (`core-1`, `core-2`, `core-3`) + 2 Replicant (`replicant-1`, `replicant-2`) cluster.
- `jmqx.cluster.raft.routeShards=4`, `jmqx.cluster.raft.sessionShards=4`, `jmqx.cluster.raft.electionTimeoutMs=1000`.
- Active test MQTT publisher/subscriber load on Replicant nodes.

**Exact Commands**:

```bash
# 1. Record baseline cluster membership
curl -sf "http://$CORE1:18081/api/v2/cluster/members" \
  -H "Authorization: Bearer $TOKEN" | jq

# 2. Force-kill the current Core leader process (example: core-1)
ssh ops@$CORE1 "sudo pkill -9 -f jmqx-app.jar"

# 3. Wait 3 seconds and check cluster members from a surviving Core node
sleep 3
curl -sf "http://$CORE2:18081/api/v2/cluster/members" \
  -u "admin:$ADMIN_PASSWORD" | jq

# 4. Verify Raft writes still commit via a Replicant/Core endpoint
curl -sf -X POST "http://$CORE2:18081/api/v2/rules" \
  -u "admin:$ADMIN_PASSWORD" -H 'Content-Type: application/json' \
  -d '{
    "id": "drill-failover-check",
    "sql": "SELECT clientid, payload FROM \"drill/failover/#\"",
    "actions": [{"type": "log"}]
  }' | jq
```

**Expected Logs, Metrics & API Output**:
- Remaining two Core nodes complete Multi-Raft election across all metadata shard groups within ~`1000ms` (`electionTimeoutMs`).
- `jmqx_cluster_members_active` drops from `5` to `4` after `leaseTtlMs` (`15000ms`).
- `POST /api/v2/rules` returns HTTP `200` with the new rule persisted.

**Pass Criteria**:
- New Leader elected automatically with no manual intervention.
- Ongoing MQTT publish/subscribe traffic on surviving Replicant nodes continues without disconnect storms.
- Rule write commits cleanly and appears on `GET /api/v2/rules` from both `core-2` and `core-3`.

---

### Drill 2: Single Core Offline Restart & Log/Snapshot Catch-Up {#drill-2}

**Objective**: Confirm a restarted Core node rejoins the Multi-Raft quorum automatically and catches up on all missed rules, retained messages, and session metadata via log replay or compacted snapshots.

**Prerequisites**:
- Completed Drill 1 (`core-1` is stopped while `drill-failover-check` rule and new retained messages exist on `core-2`/`core-3`).

**Exact Commands**:

```bash
# 1. Start core-1 back up (via systemd or your deployment manager)
ssh ops@$CORE1 "sudo systemctl start jmqx"

# 2. Poll readiness and cluster membership until core-1 rejoins
until curl -sf "http://$CORE1:18081/readyz" | grep -q '"READY"'; do sleep 2; done
curl -sf "http://$CORE1:18081/api/v2/cluster/members" \
  -u "admin:$ADMIN_PASSWORD" | jq

# 3. Verify missed rule replicated to core-1
curl -sf "http://$CORE1:18081/api/v2/rules" \
  -u "admin:$ADMIN_PASSWORD" | jq '.rules[] | select(.id == "drill-failover-check")'

# 4. Inspect Raft snapshot metrics on core-1
curl -sf "http://$CORE1:18081/metrics" | grep '^jmqx_cluster_raft_snapshot_'

# 5. Clean up drill rule
curl -sf -X DELETE "http://$CORE1:18081/api/v2/rules/drill-failover-check" \
  -u "admin:$ADMIN_PASSWORD" | jq
```

**Expected Logs, Metrics & API Output**:
- Startup logs show `[CLUSTER][CORE][MULTI-RAFT] started groups=...` and (when catching up across a truncated log boundary) `[CLUSTER][CORE][MULTI-RAFT] snapshot loaded group=...`.
- `jmqx_cluster_raft_snapshot_load_success` increments if snapshot install was required; `jmqx_cluster_raft_snapshot_entries` reflects the loaded state size.
- `jmqx_cluster_members_active` returns to `5`.

**Pass Criteria**:
- `/readyz` returns `200 {"status":"READY"}`.
- `GET /api/v2/rules` on `core-1` returns `drill-failover-check` identical to `core-2`/`core-3`.
- Retained messages and persistent sessions written while `core-1` was offline are intact.

---

### Drill 3: Replicant Transient Network Partition (`< 15s` vs `> 15s`) {#drill-3}

**Objective**: Validate both recovery paths around `jmqx.cluster.nodeDownCleanupDelayMs` (default `15000ms`):
- **Short partition (`< 15s`)**: Automatic reconnect and lossless incremental replay from the last acknowledged offset without rebuilding global routes.
- **Long partition (`> 15s`)**: Core triggers delayed route cleanup for the departed Replicant; upon reconnection, the Replicant rebuilds its route table via full snapshot synchronization.

**Prerequisites**:
- Active cluster with MQTT subscribers connected to `replicant-1` (`10.0.0.21`) and publishers on `replicant-2`.
- `sudo` access on `replicant-1` for `iptables` (always prepare an automatic rollback timer!).

**Exact Commands**:

```bash
# Phase A: Short partition (5s < nodeDownCleanupDelayMs=15000)
ssh ops@$REP1 "sudo iptables -I OUTPUT -p tcp --dport 7800 -j DROP && sleep 5 && sudo iptables -D OUTPUT -p tcp --dport 7800 -j DROP"

# Observe recovery and cross-node forwarding metrics
curl -sf "http://$REP1:18081/metrics" | grep -E '^jmqx_cluster_(members_active|forward_|frames_dropped)'

# Phase B: Extended partition (20s > nodeDownCleanupDelayMs=15000)
ssh ops@$REP1 "sudo iptables -I OUTPUT -p tcp --dport 7800 -j DROP && sleep 20 && sudo iptables -D OUTPUT -p tcp --dport 7800 -j DROP"

# Wait for membership heartbeat + snapshot rebuild, then verify subscribers still receive messages
sleep 10
curl -sf "http://$CORE1:18081/api/v2/cluster/members" \
  -u "admin:$ADMIN_PASSWORD" | jq
```

**Expected Logs, Metrics & API Output**:
- **Phase A (5s)**: `replicant-1` reconnects within `reconnectBackoffMs` (`1000ms`) and replays missed events from Core's replay buffer (`replay.maxEvents=200000`). `jmqx_cluster_members_active` remains stable and global routes are **not** torn down.
- **Phase B (20s)**: After `15000ms`, Core cleans up stale routes owned by `replicant-1` and `jmqx_cluster_members_active` dips by `1`. Once port `7800` reopens, `replicant-1` re-registers and executes a full route snapshot rebuild.

**Pass Criteria**:
- Zero permanent route loss in either Phase A or Phase B.
- After Phase B completes, cross-node publishes from `replicant-2` resume arriving on `replicant-1` subscribers, and `jmqx_cluster_members_active` returns to `5`.
- `iptables` rules are confirmed removed (`sudo iptables -L OUTPUT -n | grep 7800` returns empty).

---

### Drill 4: Graceful Drain Zero-Loss Migration {#drill-4}

**Objective**: Verify that initiating graceful drain flips `/readyz` to `503`, rejects new `CONNECT` packets, throttles disconnects via MQTT 5.0 `DISCONNECT 0x8B` (`Server Shutting Down`), and migrates clients cleanly to healthy nodes without a reconnect storm.

**Prerequisites**:
- Multiple Replicant nodes behind a load balancer / Kubernetes Service.
- Active MQTT 5.0 client load (for example, 5,000 connections) distributed across Replicant nodes.

**Exact Commands**:

```bash
# 1. Start graceful drain at 500 sessions/sec (default is 500; valid range 10..50000)
curl -sf -X POST "http://$REP1:18081/api/v2/node/drain" \
  -u "admin:$ADMIN_PASSWORD" -H 'Content-Type: application/json' \
  -d '{"ratePerSecond": 500}' | jq

# 2. Immediately verify /readyz returns HTTP 503 DRAINING
curl -i -s "http://$REP1:18081/readyz"

# 3. Poll drain progress until remainingSessions reaches 0
watch -n 1 "curl -sf http://$REP1:18081/api/v2/node/drain -u 'admin:$ADMIN_PASSWORD' | jq"

# 4. Confirm Prometheus drain gauge flipped to 1
curl -sf "http://$REP1:18081/metrics" | grep '^jmqx_node_draining'
```

**Expected Logs, Metrics & API Output**:
- `GracefulDrainController` logs:
  - `[DRAIN] started draining sessions=5000, ratePerSecond=500`
  - `[DRAIN] completed disconnecting 5000 sessions`
- `GET /readyz` immediately returns:
  ```text
  HTTP/1.1 503 Service Unavailable
  {"status":"DRAINING","remainingSessions":<n>}
  ```
- `jmqx_node_draining` equals `1`.
- Connected MQTT 5.0 clients receive `DISCONNECT` with reason code `0x8B` (`Server Shutting Down`) and reconnect onto healthy peer nodes.

**Pass Criteria**:
- Load balancer removes `replicant-1` from backend rotation before mass disconnection finishes.
- `remainingSessions` reaches `0` over ~`10s` (`5000 / 500`), and total cluster `sum(jmqx_connections_active)` recovers to `5000` with no sustained connection-error spike.
- No unexpected increase in `jmqx_broker_inflight_abandoned_after_retries`.

## 3. Symptom & Error-Code Troubleshooting Matrix (15 Items) {#troubleshooting-matrix}

| # | Symptom / Error Code | Root Cause | Resolution |
| --- | --- | --- | --- |
| 1 | `Unable to make field ... ArrayList.elementData accessible` | Missing JVM module-open flags required for serialization/reflection. | Add `--add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED` to the `java` command line. |
| 2 | `LOCK: No locks available` (RocksDB) | Two JMQX processes opened the same local data directory, or storage sits on NFS without file locking. | Give every node its own dedicated local directory or separate Kubernetes PVC (`ReadWriteOnce`). Never share a RocksDB path across pods. |
| 3 | `Too many open files` | OS file descriptor limit (`ulimit -n`) exhausted under high MQTT concurrency. | Raise `nofile` (`LimitNOFILE=1048576` in systemd, `ulimit -n 1048576` in shell/container runtime) and check `fs.file-max` on Linux hosts. |
| 4 | Admin API returns HTTP `429` (`too many failed login attempts`) | `LoginThrottle` locked out the client IP after `5` failures inside `60s` (Basic auth and password changes count too). | Honor the `Retry-After` header (`30s` base, doubling to `600s` max). Fix the bad password in scripts/browsers; a valid login clears the IP record. |
| 5 | Central console stops updating; peer logs show HTTP `401` on `/api/v1/internal/*` | Admin password was rotated on the receiver while peer reporters still send the old Basic credentials. | Update reporter credentials across peer nodes to match the new password, or configure `jmqx.admin.panel.internalToken` and send `X-Jmqx-Internal-Token` on internal reporting callers. |
| 6 | Auth or ACL YAML edits are ignored on restart | `data/admin-state-rocksdb` already exists—YAML security config is imported on **first start only**. | Apply changes via the [Admin Console](./admin-console.md) / REST API (`/api/v1/*`), or explicitly back up and reset `data/admin-state-rocksdb` if reprovisioning. |
| 7 | `CONNACK 0x87` (`Not Authorized`) even with valid login credentials | Client declared a Last Will topic that fails the `PUBLISH` ACL check, or the user is blocked by auth/ACL rules. | Check `jmqx_security_acl_deny` and [Authorization](../features/authorization.md). Ensure the client's ACL permits `PUBLISH` on its Will topic as well as regular publish topics. |
| 8 | `SUBACK 0x8F` (`Topic Filter Invalid`) or `0x9E` (`Shared Subscriptions Not Supported`) | `0x8F`: malformed topic filter (e.g., invalid `+`/`#` wildcard placement or empty `$share` group). `0x9E`: shared subscriptions disabled or rejected by server capability. | Validate topic filter syntax (e.g., `$share/{group}/{filter}`), confirm broker config enables shared subscriptions, and inspect live trace logs via `/api/v2/traces`. |
| 9 | `DISCONNECT 0x82` (`Protocol Error`) or `0x8E` (`Session Taken Over`) | `0x82`: client sent a malformed packet or violated MQTT 5.0 flow/property rules. `0x8E`: another connection authenticated with the same `clientId`. | For `0x82`, capture packets with `/api/v2/traces` and inspect client library MQTT version/properties. For `0x8E`, enforce unique `clientId` values per device so siblings do not kick each other off. |
| 10 | Unsure whether Linux enabled `io_uring` or `epoll` | `NettyTransportSupport` auto-selects `io_uring` → `epoll` → `kqueue` → `nio`, falling back to `nio` if native libraries/kernel support are missing. | Inspect startup logs for the transport mode line, or force explicitly via `-Djmqx.transport.type=io_uring` or `-Djmqx.transport.type=epoll` (verify native deps & kernel version if it falls back to `NIO`). |
| 11 | Shared subscription consumers receive no messages | Invalid format, topic mismatch, missing ACL permission, unwritable socket, or unelected Raft metadata shard. | Verify in order: (1) `$share/{group}/{filter}` syntax; (2) topic matches filter; (3) ACL permits `SUBSCRIBE` and publisher `PUBLISH`; (4) consumer socket healthy; (5) Core Raft quorum has an active Leader. |
| 12 | Core nodes fail to form quorum (`raft.serverId=0.0.0.0:17800`) | `jmqx.cluster.raft.serverId` was set to wildcard `0.0.0.0`, which peer Core nodes cannot dial for Raft RPCs. | Set `jmqx.cluster.raft.serverId` to the node's real routable IP or headless DNS FQDN (e.g., `10.0.0.11:17800` or `jmqx-core-0.jmqx-core-headless:17800`). |
| 13 | Docker container crashes with `Permission denied` on data/log directories | Host bind-mount is owned by `root`, whereas the container runs as non-root uid `1000`. | Fix host directory ownership (`sudo chown -R 1000:1000 /path/to/jmqx-data`) or set `securityContext.fsGroup: 1000` in Kubernetes manifests. |
| 14 | `POST /api/v2/rules` returns HTTP `400` (`invalid sql`) | `RuleSqlParser` rejected SQL syntax (for example, missing `FROM "topicFilter"` or unquoted topic containing `/`). | Fix the SQL expression per the returned `message` field. Existing active rules remain untouched. See [SQL Rule Engine](../features/rule-engine.md). |
| 15 | QoS 0 messages silently dropped (`jmqx_broker_publish_dropped_not_writable` rising) | Slow subscriber socket buffers are full; broker intentionally sheds QoS 0 frames to protect heap and healthy peers. | Identify slow consumers via `jmqx_connections_active` / trace logs, scale out consumer workers or shared subscription groups, or upgrade critical telemetry to QoS 1 with appropriate session expiry. |
