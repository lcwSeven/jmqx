---
sidebar_position: 1
title: "Multi-Node Cluster Deployment"
description: "Deploy a production 3-Core + N-Replicant JMQX cluster on bare metal or VMs with the complete 8-port firewall matrix, ZGC JVM launch templates, systemd service units, configuration override layering, and post-launch verification."
---

# Multi-Node Cluster Deployment

## 1. What Problem It Solves

Running a single MQTT broker process works for development, but production IoT deployments face two competing demands:

- **Strict consistency for shared state**: topic subscriptions, persistent sessions, retained messages, rules, and cluster membership must survive node crashes without split-brain.
- **Elastic connection capacity**: tens of thousands of long-lived device connections and bursty publish workloads must scale horizontally without slowing down consensus writes.

JMQX solves this by splitting a cluster into two node roles—a small **Core** quorum (typically 3 or 5 nodes) that coordinates replicated state over Multi-Raft, and an elastic **Replicant** pool (`N` nodes) that terminates client connections and forwards messages peer-to-peer. This guide covers deploying that topology on bare metal or virtual machines with production firewall rules, JVM tuning, `systemd` lifecycle management, and verification checks.

For the full architecture diagram, role comparison matrix, and replication sequence diagrams, see [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md).

## 2. Internal Mechanism

### 2.1 Configuration Override Layering

At startup, `JmqxConfig.loadDefault()` flattens YAML resources from the classpath in fixed order, then applies JVM `-D` system properties on top:

```mermaid
flowchart LR
  A["Module defaults<br/>(config/broker.yaml, cluster.yaml, admin.yaml, ...)"] --> B["Override file<br/>(jmqx.yaml on classpath)"]
  B --> C["JVM system properties<br/>(-Djmqx.* flags)"]
  C --> D["Effective runtime config"]
```

The exact classpath load order is:

1. `config/broker.yaml`
2. `config/security-auth.yaml`
3. `config/security-acl.yaml`
4. `config/retained.yaml`
5. `config/shared.yaml`
6. `config/cluster.yaml`
7. `config/admin.yaml`
8. `config/bridge.yaml`
9. `jmqx.yaml`

Any non-blank `-D` property (for example `-Djmqx.cluster.raft.serverId=10.0.0.11:17800`) overrides every YAML layer. Keep cluster-wide defaults in `jmqx.yaml` and inject per-node identity (`id`, `serverId`, `advertiseEndpoint`) through the launch command or `systemd` environment file so the same artifact runs cleanly across every host.

### 2.2 Complete 8-Port Firewall Matrix

Every JMQX node uses a well-defined subset of eight TCP ports separated into public ingress, cluster-internal RPC, consensus-only traffic, and operational control plane:

| Port | Config Key | Protocol | Default Bind | Purpose | Security Zone |
| --- | --- | --- | --- | --- | --- |
| `1883` | `jmqx.broker.port` | TCP (MQTT 3.1.1 / 5.0) | `0.0.0.0` | Plaintext MQTT device ingress | Public / Load Balancer |
| `8883` | `jmqx.broker.mqtts.port` | TLS (MQTTS) | `0.0.0.0` | Encrypted MQTT device ingress (disabled by default) | Public / Load Balancer |
| `8083` | `jmqx.broker.websocket.port` | HTTP/WS (`/mqtt`) | `0.0.0.0` | MQTT over WebSocket for web/mobile clients | Public / Load Balancer |
| `8084` | `jmqx.broker.wss.port` | HTTPS/WSS (`/mqtt`) | `0.0.0.0` | Encrypted MQTT over WebSocket (disabled by default) | Public / Load Balancer |
| `7800` | `jmqx.cluster.core.port` | Custom Netty RPC | `0.0.0.0` | Core metadata service, state replication, and replay push | Cluster internal only |
| `7900` | `jmqx.cluster.message.port` | Zero-copy direct `ByteBuf` TLV | `0.0.0.0` | Cross-node publish forwarding (`stripesPerPeer: 4`) | Cluster internal only |
| `17800` | `jmqx.cluster.raft.serverId` | Raft RPC | Routable IP / FQDN | Multi-Raft consensus, log replication, leader election | **Core internal only** |
| `18081` | `jmqx.admin.panel.port` | HTTP / HTTPS | `127.0.0.1` | Admin Console (`/admin`), API v2, `/healthz`, `/readyz`, `/metrics` | Internal / Monitoring |

:::warning[Do Not Expose Internal Ports]
Never expose ports `7800`, `7900`, or `17800` to the public internet or client subnets. Only `Core` nodes listen on `17800`. For `18081`, keep it bound to `127.0.0.1` or an isolated management VLAN and enable TLS as described in [TLS & Load Balancing](./tls-and-load-balancing.md).
:::

### 2.3 Cross-Node Discovery & Data Flow

When Device A publishes on `Replicant-1` and Device B subscribes on `Replicant-2`:

1. Device B subscribes on `Replicant-2`, which forwards the metadata command to a Core leader on port `7800`.
2. Core replicates the route update across the Multi-Raft quorum on port `17800` (`routeShards: 4` and `sessionShards: 4` by default) and pushes the update to all nodes over port `7800`.
3. Device A publishes to `Replicant-1`, which performs a local lock-free route lookup without calling Core.
4. `Replicant-1` sends the payload directly to `Replicant-2` over striped connections on port `7900` (`stripesPerPeer: 4`), and `Replicant-2` delivers it to Device B.

Dynamic membership heartbeats renew leases every `5000 ms` (`leaseTtlMs: 15000`), automatically updating the peer forwarding map (`nodeEndpoints`) across all live nodes.

## 3. Production Launch Setup (3 Core + N Replicant)

Assume the following private-network topology:

- **Core nodes**: `core-1` (`10.0.0.11`), `core-2` (`10.0.0.12`), `core-3` (`10.0.0.13`)
- **Replicant nodes**: `replicant-1` (`10.0.0.21`), `replicant-2` (`10.0.0.22`), ...
- **Install directory**: `/opt/jmqx` with artifact `/opt/jmqx/jmqx-app.jar` and dedicated OS user `jmqx`

### 3.1 Prepare OS User, Directories, and Shared `jmqx.yaml`

Run on every host before starting the service:

```bash
sudo useradd --system --home-dir /opt/jmqx --shell /usr/sbin/nologin jmqx || true
sudo mkdir -p /opt/jmqx/config /var/lib/jmqx/rocksdb /var/lib/jmqx/raft /var/lib/jmqx/admin-rocksdb
sudo chown -R jmqx:jmqx /opt/jmqx /var/lib/jmqx
```

Place shared cluster settings in `/opt/jmqx/config/jmqx.yaml` (and add `/opt/jmqx/config` to the Java classpath, or pass them directly as `-D` flags):

```yaml title="/opt/jmqx/config/jmqx.yaml"
jmqx:
  cluster:
    coreEndpoints: 10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800
    membership:
      enabled: true
      heartbeatIntervalMs: 5000
      leaseTtlMs: 15000
    message:
      bindHost: 0.0.0.0
      port: 7900
      stripesPerPeer: 4
    raft:
      groupId: jmqx-metadata
      routeShards: 4
      sessionShards: 4
      initialConf: 10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800
      electionTimeoutMs: 1000
      snapshotIntervalSecs: 1800
  admin:
    panel:
      enabled: true
      host: 0.0.0.0
      port: 18081
      basePath: /admin
```

### 3.2 Bare-Metal / VM Launch Templates

JMQX runs on **Java 25** with **ZGC** and **Compact Object Headers** (`-XX:+UseZGC -XX:+UseCompactObjectHeaders`) to keep tail latencies flat and reduce per-session heap footprint.

```bash title="Core Node 1 (core-1 @ 10.0.0.11)"
java -Xms4g -Xmx4g \
  -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=core-1 \
  -Djmqx.cluster.role=core \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.raft.routeShards=4 \
  -Djmqx.cluster.raft.sessionShards=4 \
  -Djmqx.cluster.raft.serverId=10.0.0.11:17800 \
  -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 \
  -Djmqx.cluster.raft.dataPath=/var/lib/jmqx/raft \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 \
  -Djmqx.storage.durability=balanced \
  -Djmqx.storage.rocksdb.path=/var/lib/jmqx/rocksdb \
  -Djmqx.admin.panel.persistence.rocksdb.path=/var/lib/jmqx/admin-rocksdb \
  -Djmqx.admin.auth.password="${JMQX_ADMIN_PASS}" \
  -jar /opt/jmqx/jmqx-app.jar
```

On `core-2` and `core-3`, change `jmqx.node.id`, `jmqx.cluster.raft.serverId`, and `jmqx.cluster.message.advertiseEndpoint` to `10.0.0.12` and `10.0.0.13` respectively.

```bash title="Replicant Node 1 (replicant-1 @ 10.0.0.21)"
java -Xms4g -Xmx4g \
  -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=replicant-1 \
  -Djmqx.cluster.role=replicant \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.21:7900 \
  -Djmqx.storage.durability=memory_first \
  -Djmqx.storage.rocksdb.path=/var/lib/jmqx/rocksdb \
  -Djmqx.admin.panel.persistence.rocksdb.path=/var/lib/jmqx/admin-rocksdb \
  -Djmqx.admin.auth.password="${JMQX_ADMIN_PASS}" \
  -jar /opt/jmqx/jmqx-app.jar
```

:::tip[Durability Mode Selection]
Use `balanced` on **Core** nodes so replicated state and persistent sessions remain crash-resilient, and `memory_first` on **Replicant** nodes to maximize throughput for edge connections. See [Persistence & Durability](../features/persistence-and-durability.md) for the exact WAL and fsync trade-offs.
:::

### 3.3 Systemd Unit File

Manage each bare-metal or VM node with a dedicated `systemd` unit that raises the open-file descriptor limit to `2097152` and drains connections gracefully before stopping:

```ini title="/etc/systemd/system/jmqx.service"
[Unit]
Description=JMQX Distributed MQTT Broker
Documentation=https://lcwseven.github.io/jmqx/
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=jmqx
Group=jmqx
WorkingDirectory=/opt/jmqx
EnvironmentFile=/etc/jmqx/node.env

LimitNOFILE=2097152
LimitNPROC=65535
TasksMax=infinity

ExecStart=/usr/bin/java ${JMQX_JAVA_OPTS} -jar /opt/jmqx/jmqx-app.jar
ExecStop=/bin/sh -c 'curl -sf -u "admin:${JMQX_ADMIN_PASS}" -X POST http://127.0.0.1:18081/api/v2/node/drain -H "Content-Type: application/json" -d "{\"ratePerSecond\":500}" >/dev/null 2>&1 && sleep 15 || true'
ExecStop=/bin/kill -TERM $MAINPID

TimeoutStopSec=90
Restart=on-failure
RestartSec=5
StandardOutput=journal
StandardError=journal

[Install]
WantedBy=multi-user.target
```

Create `/etc/jmqx/node.env` with mode `0600` (`sudo chown jmqx:jmqx /etc/jmqx/node.env`) containing node-specific flags:

```bash title="/etc/jmqx/node.env (example for core-1)"
JMQX_ADMIN_PASS=replace-with-strong-password
JMQX_JAVA_OPTS="-Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.node.id=core-1 -Djmqx.cluster.role=core -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 -Djmqx.cluster.raft.routeShards=4 -Djmqx.cluster.raft.sessionShards=4 -Djmqx.cluster.raft.serverId=10.0.0.11:17800 -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 -Djmqx.cluster.raft.dataPath=/var/lib/jmqx/raft -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 -Djmqx.storage.durability=balanced -Djmqx.storage.rocksdb.path=/var/lib/jmqx/rocksdb -Djmqx.admin.panel.persistence.rocksdb.path=/var/lib/jmqx/admin-rocksdb -Djmqx.admin.auth.password=replace-with-strong-password"
```

Reload `systemd`, start all three Core nodes together so the initial Multi-Raft quorum elects a leader cleanly, then start Replicants:

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now jmqx
sudo systemctl status jmqx
sudo journalctl -u jmqx -n 50 --no-pager
```

### 3.4 Post-Launch Cluster Verification

Run these three checks once all nodes are up:

```bash title="1. Check node status and readiness"
export ADMIN_PASSWORD="replace-with-strong-password"

curl -s http://10.0.0.11:18081/healthz
# {"status":"UP"}

curl -s http://10.0.0.11:18081/readyz
# {"status":"READY"}

curl -s -u "admin:$ADMIN_PASSWORD" http://10.0.0.11:18081/api/v2/status | jq .
```

Example response fields from `GET /api/v2/status`:

```json
{
  "nodeId": "core-1",
  "nodeRole": "core",
  "nodeIp": "10.0.0.11",
  "javaVersion": "25",
  "activeConnections": 0,
  "activeSessions": 0,
  "activeSubscriptions": 0,
  "retainedCount": 0,
  "activeTraces": 0,
  "inboundBytes": 0,
  "outboundBytes": 0,
  "uptimeMs": 48210,
  "websocketPort": 8083,
  "websocketPath": "/mqtt",
  "draining": false,
  "heapUsedBytes": 214748364,
  "heapMaxBytes": 4294967296,
  "ruleCount": 0
}
```

```bash title="2. Confirm all Core and Replicant members hold active leases"
curl -s -u "admin:$ADMIN_PASSWORD" http://10.0.0.11:18081/api/v2/cluster/members | jq .
```

Verify that every node appears in `members` with its expected `nodeId`, `role` (`CORE` or `REPLICANT`), `messageEndpoint` (`<host>:7900`), `rpcEndpoint`, and `draining: false`.

```bash title="3. Cross-node MQTT publish/subscribe smoke test"
# Terminal A: subscribe on replicant-2 (10.0.0.22)
mosquitto_sub -h 10.0.0.22 -p 1883 -V mqttv5 -t 'cluster/smoke/test' -C 1 -W 10 -v

# Terminal B: publish to replicant-1 (10.0.0.21)
mosquitto_pub -h 10.0.0.21 -p 1883 -V mqttv5 -t 'cluster/smoke/test' -m 'hello-cross-node'
```

If Terminal A prints `cluster/smoke/test hello-cross-node`, metadata replication (`7800`), Multi-Raft quorum (`17800`), and direct peer forwarding (`7900`) are all functioning end to end.

## 4. Key Parameters & Metrics

| Parameter | Default | Recommended (Prod) | Notes |
| --- | --- | --- | --- |
| `jmqx.node.id` | `node-1` | Unique hostname / ID | Must be unique across the entire cluster |
| `jmqx.cluster.role` | `core` | `core` (3 or 5) / `replicant` (`N`) | Separates consensus from edge traffic |
| `jmqx.cluster.raft.routeShards` | `4` | `4` (Core) | Multi-Raft shards for route writes; `0` falls back to legacy single-group |
| `jmqx.cluster.raft.sessionShards` | `4` | `4` (Core) | Multi-Raft shards for session writes; `0` falls back to legacy single-group |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` | `1800` | Periodic snapshot & log compaction interval; `0` disables |
| `jmqx.cluster.raft.electionTimeoutMs` | `1000` | `1000` | Raise carefully on high-latency cross-AZ links |
| `jmqx.cluster.message.stripesPerPeer` | `4` | `4` | Parallel TCP stripes on port `7900` per peer pair |
| `jmqx.cluster.dispatch.async.queueCapacity` | `100000` | `100000` | Async cross-node publish forwarding queue |
| `jmqx.cluster.membership.heartbeatIntervalMs` | `5000` | `5000` | Lease renewal interval |
| `jmqx.cluster.membership.leaseTtlMs` | `15000` | `15000` | Must be greater than `2 × heartbeatIntervalMs` |
| `jmqx.cluster.replay.maxEvents` | `200000` | `200000` | Core replay buffer capacity for lagging Replicants |
| `jmqx.storage.durability` | `balanced` | `balanced` (Core) / `memory_first` (Replicant) | Storage WAL/fsync durability policy |

For the full list of runtime keys across all modules, see [Configuration Reference](../best-practices/configuration-reference.md). For monitoring dashboards and Prometheus alerts, see [Observability & Tracing](./observability-and-tracing.md).

## 5. Constraints & Gotchas

- **`jmqx.cluster.raft.serverId` must never be `0.0.0.0`**: Raft peers dial each other using the exact `host:port` string advertised in `serverId` and `initialConf`. Always use a real private IP or resolvable FQDN.
- **Unique `jmqx.node.id` per process**: Duplicate node IDs overwrite each other's membership leases and corrupt routing tables.
- **Separate data directories per node**: When co-locating multiple test nodes on one VM, isolate all three storage paths (`jmqx.cluster.raft.dataPath`, `jmqx.storage.rocksdb.path`, and `jmqx.admin.panel.persistence.rocksdb.path`). RocksDB holds an exclusive `LOCK` file per directory.
- **Keep `routeShards=4` and `sessionShards=4` in production**: Setting both to `0` falls back to a legacy single-group Raft consensus log, creating a single-leader bottleneck under high churn.
- **Role-appropriate durability**: Never run Core nodes with `memory_first` in production unless you accept losing recent metadata on sudden power loss.
- **Admin password bootstrap**: Leaving `jmqx.admin.auth.password` at its well-known default (`public`) causes JMQX to generate a random password once on first boot and print it in the log. Afterwards the persisted password wins—set it explicitly before configuring automated `ExecStop` drain scripts.
- **Cross-node latency**: Place all Core nodes within the same low-latency region (preferring 3 availability zones with low single-digit millisecond RTT). Verify quorum resilience using [Failure Drills](./failure-drills.md).

## Related Guides

- [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md)
- [TLS & Load Balancing](./tls-and-load-balancing.md)
- [Kubernetes & Helm Deployment](./kubernetes-and-helm.md)
- [Admin Console Operations](./admin-console.md)
- [Observability & Tracing](./observability-and-tracing.md)
- [Failure Drills](./failure-drills.md)
