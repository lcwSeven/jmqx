---
sidebar_position: 3
title: "Complete Configuration Reference (All 9 YAML Files)"
description: "100% source-aligned configuration dictionary covering all 9 module YAML files in jmqx-app/src/main/resources/config/, the jmqx.yaml override layer, JVM system properties, and admin-state-store precedence rules."
---

Every configuration key in JMQX is loaded from modular YAML files on the classpath, merged with an environment override layer, and optionally overridden per key via JVM `-D` system properties. This page is verified **key-by-key** against all 9 YAML files in `jmqx-app/src/main/resources/config/` plus `jmqx.yaml`.

## Precedence Hierarchy & Override Layering

`JmqxConfig.loadDefault()` flattens YAML files into dotted keys in strict order from lowest to highest priority:

```text
1. Code defaults (Java property objects)
2. config/broker.yaml
3. config/security-auth.yaml
4. config/security-acl.yaml
5. config/retained.yaml
6. config/shared.yaml
7. config/cluster.yaml
8. config/admin.yaml
9. config/bridge.yaml
10. jmqx.yaml (environment override layer)
11. JVM system properties (-Dkey=value)   ← highest precedence for YAML keys
```

`config/rules.yaml` is loaded separately by `DeclarativeRuleLoader`, followed by an optional external file specified with `-Djmqx.rules.file=<path>`.

:::warning Critical admin-state-store precedence (first start only!)
When `jmqx.admin.panel.persistence.enabled=true` (the default), the embedded admin state store (`data/admin-state-rocksdb`) and `cf_admin` rule store take over **after the very first start**:
- **Admin password (`jmqx.admin.auth.password`)**: Applied **only on first start**. Leaving the factory placeholder `public` generates a random password printed once in the log. After first boot, the persisted password (changed via console or API) always wins over YAML and `-D`.
- **Auth & ACL chains (`jmqx.auth.chain`, `jmqx.acl.chain`)**: Imported into the admin state store on initial bootstrap. Subsequent runtime updates made via the Admin Console or `/api/v2/*` persist in RocksDB and override static YAML defaults on restart.
- **SQL rules (`jmqx.rules.definitions`)**: Rules persisted via `/api/v2/rules` in RocksDB `cf_admin` take precedence over declarative YAML defaults sharing the same `id`.
:::

### Environment Override Example (`jmqx.yaml`)

Keep only environment-specific overrides in `jmqx.yaml` rather than duplicating all 9 module files:

```yaml title="jmqx.yaml"
jmqx:
  node:
    id: node-prod-1
  cluster:
    role: core
    coreEndpoints: core-1:7800,core-2:7800,core-3:7800
  broker:
    port: 1883
    maxQos: 2
    maxSubscriptionsPerClient: 1000
    rateLimit:
      clientId:
        enabled: true
        perSecond: 300
      connect:
        enabled: true
        globalPerSecond: 200
        ipPerSecond: 20
        strategy: token_bucket
```

### Runtime JVM-Only Properties

These properties are read directly via `System.getProperty(...)` rather than `JmqxConfig`:

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.transport.type` | `auto` | All | Netty 4.2 native transport override: `auto`, `io_uring`, `epoll`, `kqueue`, or `nio` |
| `jmqx.rules.file` | *(empty)* | All | Path to an external declarative SQL rules YAML file loaded after classpath `config/rules.yaml` |

---

## 1. `config/broker.yaml` (Listeners, Session, TLS & Rate Limiting) {#cfg-broker}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.broker.host` | `0.0.0.0` | All | Bind address for the MQTT TCP listener |
| `jmqx.broker.port` | `1883` | All | Listening port for MQTT TCP |
| `jmqx.broker.bossThreads` | `1` | All | Netty acceptor (`boss`) event-loop thread count |
| `jmqx.broker.workerThreads` | `0` | All | Netty I/O `worker` thread count (`0` = Netty default, `2 × CPUs`) |
| `jmqx.broker.readerIdleSeconds` | `120` | All | Read idle timeout in seconds (`0` disables; overridden by `KeepAlive × 1.5` after `CONNECT`) |
| `jmqx.broker.maxQos` | `2` | All | Maximum QoS supported by the broker (`0`, `1`, or `2`) |
| `jmqx.broker.publish.noLocalEnabled` | `false` | All | Broker-wide loopback suppression (non-MQTT legacy switch; MQTT 5.0 `No Local` option is honored regardless) |
| `jmqx.broker.session.persistentExpirySeconds` | `604800` | All | Post-disconnect lifetime (seconds) for MQTT 3.1.1 `cleanSession=0` sessions (`0` = never expire; MQTT 5.0 uses `Session Expiry Interval`) |
| `jmqx.broker.maxSubscriptionsPerClient` | `1000` | All | Maximum topic subscriptions permitted per client session |
| `jmqx.broker.maxWillPayloadBytes` | `1048576` | All | Maximum Last Will payload size in bytes (`CONNECT` rejected if exceeded) |
| `jmqx.broker.websocket.enabled` | `true` | All | Enable MQTT over WebSocket listener |
| `jmqx.broker.websocket.host` | `0.0.0.0` | All | Bind address for WebSocket listener |
| `jmqx.broker.websocket.port` | `8083` | All | Listening port for WebSocket |
| `jmqx.broker.websocket.path` | `/mqtt` | All | HTTP upgrade path for WebSocket |
| `jmqx.broker.wss.enabled` | `false` | All | Enable MQTT over WebSocket Secure (TLS) listener |
| `jmqx.broker.wss.host` | `0.0.0.0` | All | Bind address for WSS listener |
| `jmqx.broker.wss.port` | `8084` | All | Listening port for WSS |
| `jmqx.broker.wss.path` | `/mqtt` | All | HTTP upgrade path for WSS |
| `jmqx.broker.mqtts.enabled` | `false` | All | Enable MQTT over TLS listener |
| `jmqx.broker.mqtts.host` | `0.0.0.0` | All | Bind address for MQTTS listener |
| `jmqx.broker.mqtts.port` | `8883` | All | Listening port for MQTTS |
| `jmqx.broker.tls.certChainFile` | `""` | All | PEM certificate chain path shared by MQTTS and WSS |
| `jmqx.broker.tls.privateKeyFile` | `""` | All | PEM private key path shared by MQTTS and WSS |
| `jmqx.broker.tls.privateKeyPassword` | `""` | All | Optional password for encrypted TLS private key |
| `jmqx.broker.rateLimit.clientId.enabled` | `false` | All | Enable per-`clientId` `PUBLISH` throttling |
| `jmqx.broker.rateLimit.clientId.perSecond` | `0` | All | Allowed `PUBLISH` rate per `clientId` per second |
| `jmqx.broker.rateLimit.ip.enabled` | `false` | All | Enable per-source-IP `PUBLISH` throttling |
| `jmqx.broker.rateLimit.ip.perSecond` | `0` | All | Allowed `PUBLISH` rate per source IP per second |
| `jmqx.broker.rateLimit.publish.strategy` | `fixed_window` | All | `PUBLISH` rate-limit algorithm: `fixed_window`, `sliding_window`, or `token_bucket` |
| `jmqx.broker.rateLimit.connect.enabled` | `false` | All | Enable `CONNECT` throttling for restart/reconnect storms |
| `jmqx.broker.rateLimit.connect.globalPerSecond` | `0` | All | Global `CONNECT` attempts allowed per second |
| `jmqx.broker.rateLimit.connect.ipPerSecond` | `0` | All | Per-source-IP `CONNECT` attempts allowed per second |
| `jmqx.broker.rateLimit.connect.strategy` | `fixed_window` | All | `CONNECT` rate-limit algorithm: `fixed_window`, `sliding_window`, or `token_bucket` |
| `jmqx.broker.rateLimit.cleanupIntervalSeconds` | `60` | All | Sweep interval (seconds) for evicting stale rate-limit buckets |
| `jmqx.broker.rateLimit.idleSeconds` | `300` | All | Idle lifetime (seconds) before a rate-limit entry is evicted |

---

## 2. `config/retained.yaml` (Unified RocksDB, Retained, QoS Inflight & Will) {#cfg-retained}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.storage.rocksdb.path` | `data/jmqx-rocksdb` | Core / All | Directory for the unified 9-column-family RocksDB engine |
| `jmqx.storage.durability` | `balanced` | Core / All | Durability mode: `strict` (fsync), `balanced` (WAL without fsync), or `memory_first` (in-memory QoS/Will) |
| `jmqx.storage.async.enabled` | `true` | Core / All | Enable asynchronous RocksDB write batching |
| `jmqx.storage.async.queueCapacity` | `20000` | Core / All | Bounded capacity of the async persistence write queue |
| `jmqx.storage.async.workerCount` | `2` | Core / All | Background worker threads flushing persistence tasks |
| `jmqx.storage.async.enqueueTimeoutMs` | `2` | Core / All | Backpressure wait timeout (ms) when the async queue is full |
| `jmqx.retained.enabled` | `true` | All | Enable MQTT retained messages globally |
| `jmqx.retained.rocksdb.path` | `data/retained-rocksdb` | Core / All | Legacy standalone RocksDB path (used only when unified engine is absent) |
| `jmqx.retained.maxEntries` | `100000` | All | In-memory retained cache maximum entry count |
| `jmqx.retained.maxBytes` | `268435456` | All | In-memory retained cache maximum total bytes (`256 MiB`) |
| `jmqx.retained.maxPayloadBytes` | `1048576` | All | Maximum payload size in bytes for a single retained message (`1 MiB`) |
| `jmqx.retained.maxPersistedEntries` | `1000000` | Core / All | On-disk retained entry cap (`0` = unlimited) |
| `jmqx.retained.maxPersistedBytes` | `1073741824` | Core / All | On-disk retained byte cap (`1 GiB`; `0` = unlimited) |
| `jmqx.retained.overflowStrategy` | `evict_lru` | Core / All | Overflow policy for memory and disk caps: `evict_lru` or `reject_new` |
| `jmqx.qos1.inflight.rocksdb.path` | `data/qos1-inflight-rocksdb` | Core / All | Legacy standalone QoS 1 inflight path (unified engine uses `cf_qos1`) |
| `jmqx.qos2.inflight.rocksdb.path` | `data/qos2-inflight-rocksdb` | Core / All | Legacy standalone QoS 2 inflight path (unified engine uses `cf_qos2`) |
| `jmqx.will.persist.enabled` | `true` | Core / All | Persist Last Will messages on disk across restarts |
| `jmqx.will.persist.rocksdb.path` | `data/will-rocksdb` | Core / All | Legacy standalone Will path (unified engine uses `cf_will`) |

---

## 3. `config/shared.yaml` (Shared Subscriptions) {#cfg-shared}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.shared.maxSubscribersPerGroup` | `1000` | All | Maximum member subscribers permitted inside one `$share/<group>/<filter>` group |
| `jmqx.shared.slowConsumerStrikeThreshold` | `3` | All | Consecutive slow-consumer strikes before evicting a member from delivery rotation |

---

## 4. `config/cluster.yaml` (Role, Multi-Raft, Membership & Transport) {#cfg-cluster}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.node.id` | `node-1` | All | Unique node identifier within the cluster |
| `jmqx.cluster.role` | `core` | All | Node role: `core` (Raft metadata + persistence) or `replicant` (client edge + forwarding) |
| `jmqx.cluster.coreEndpoints` | `127.0.0.1:7800` | All | Core metadata seed endpoints (comma-separated `host:port` or `dns://<service>:<port>`) |
| `jmqx.cluster.core.bindHost` | `0.0.0.0` | Core | Bind address for the Core metadata RPC server |
| `jmqx.cluster.core.port` | `7800` | Core | Port for the Core metadata RPC server |
| `jmqx.cluster.netty.requestTimeoutMs` | `3000` | All | Inter-node multiplexed RPC request timeout (ms) |
| `jmqx.cluster.netty.reconnectBackoffMs` | `1000` | Replicant | Reconnect backoff delay (ms) after Core RPC disconnect |
| `jmqx.cluster.netty.ackBatchSize` | `64` | Replicant | Incremental replication ACK batch threshold |
| `jmqx.cluster.netty.ackFlushIntervalMs` | `200` | Replicant | Maximum delay (ms) before flushing pending replication ACKs |
| `jmqx.cluster.netty.replicantMaxInFlightEvents` | `2048` | All | Maximum unacknowledged replication events in flight to a Replicant |
| `jmqx.cluster.netty.replicantPushBatchSize` | `256` | Core | Maximum replication events pushed to a Replicant per batch |
| `jmqx.cluster.nodeDownCleanupDelayMs` | `15000` | Core | Grace window (ms) before cleaning global routes for a disconnected node |
| `jmqx.cluster.replay.maxEvents` | `200000` | Core | Bounded replay buffer length for catching up reconnecting Replicants |
| `jmqx.cluster.membership.enabled` | `true` | All | Enable dynamic lease-based cluster membership discovery |
| `jmqx.cluster.membership.heartbeatIntervalMs` | `5000` | All | Interval (ms) between membership heartbeats |
| `jmqx.cluster.membership.leaseTtlMs` | `15000` | Core | Lease TTL (ms) before a silent node is marked down |
| `jmqx.cluster.message.bindHost` | `0.0.0.0` | All | Bind address for zero-copy cross-node publish forwarding |
| `jmqx.cluster.message.port` | `7900` | All | Port for cross-node publish forwarding (TLV over striped connections) |
| `jmqx.cluster.message.stripesPerPeer` | `4` | All | Parallel striped TCP connections maintained per peer node |
| `jmqx.cluster.message.advertiseEndpoint` | `""` | All | Optional advertised `host:port` for peers behind NAT or Kubernetes DNS |
| `jmqx.cluster.nodeEndpoints` | `node-1=127.0.0.1:7900` | All | Static seed `<nodeId>=<host>:<port>` map (auto-updated by heartbeats) |
| `jmqx.cluster.dispatch.async.enabled` | `true` | All | Enable async worker pool for outbound cross-node message forwarding |
| `jmqx.cluster.dispatch.async.queueCapacity` | `100000` | All | Bounded capacity of the cross-node forwarding queue |
| `jmqx.cluster.dispatch.async.workerCount` | `4` | All | Worker threads draining cross-node forwarding tasks |
| `jmqx.cluster.dispatch.async.enqueueTimeoutMs` | `2` | All | Enqueue wait timeout (ms) when the dispatch queue is full |
| `jmqx.cluster.raft.groupId` | `jmqx-metadata` | Core | Base identifier for the Multi-Raft consensus group |
| `jmqx.cluster.raft.routeShards` | `4` | Core | Number of Raft shards for route replication (`0` selects legacy single-group) |
| `jmqx.cluster.raft.sessionShards` | `4` | Core | Number of Raft shards for session replication (`0` selects legacy single-group) |
| `jmqx.cluster.raft.serverId` | `127.0.0.1:17800` | Core | This Core node's Raft peer address (must be routable, never `0.0.0.0`) |
| `jmqx.cluster.raft.initialConf` | `127.0.0.1:17800` | Core | Comma-separated initial Raft peer addresses |
| `jmqx.cluster.raft.dataPath` | `data/raft-metadata` | Core | Directory storing Raft logs, metadata, and snapshots |
| `jmqx.cluster.raft.electionTimeoutMs` | `1000` | Core | Leader election timeout in milliseconds |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` | Core | Periodic snapshot & log-compaction interval in seconds (`0` disables periodic snapshots) |

---

## 5. `config/security-auth.yaml` (Authentication Chain & Backends) {#cfg-auth}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.auth.chain` | `""` | All | Comma-separated ordered auth chain (empty = allow all). See [Authentication](../features/authentication.md) |
| `jmqx.auth.cacheMillis` | `60000` | All | Positive/negative auth cache TTL in milliseconds |
| `jmqx.auth.http.method` | `POST` | All | HTTP method sent to the external auth endpoint |
| `jmqx.auth.http.url` | `http://127.0.0.1:8080/auth/check` | All | HTTP auth backend URL |
| `jmqx.auth.http.headers` | `content-type: application/json` | All | HTTP headers sent with auth requests |
| `jmqx.auth.http.tlsEnabled` | `false` | All | Enable TLS verification options for HTTPS auth endpoints |
| `jmqx.auth.http.bodyTemplate` | `{"username":"${username}","password":"${password}"}` | All | Request JSON template supporting `${username}` and `${password}` placeholders (multiline YAML) |
| `jmqx.auth.http.poolSize` | `4` | All | HTTP connection pool size |
| `jmqx.auth.http.rateLimitPerSecond` | `0` | All | Outbound auth HTTP request rate cap (`0` = unlimited) |
| `jmqx.auth.http.requestTimeoutMs` | `2000` | All | HTTP request read/overall timeout (ms) |
| `jmqx.auth.http.connectTimeoutMs` | `1500` | All | HTTP TCP connect timeout (ms) |
| `jmqx.auth.http.pipelineCount` | `2` | All | Pipelined HTTP worker slots |
| `jmqx.auth.builtInDatabase.accountType` | `username` | All | Lookup key for built-in DB auth (`username` or `clientId`) |
| `jmqx.auth.builtInDatabase.passwordHashAlgorithm` | `sha256` | All | Password hash algorithm for built-in DB |
| `jmqx.auth.builtInDatabase.saltPosition` | `suffix` | All | Salt concatenation position (`prefix` or `suffix`) |
| `jmqx.auth.redis.host` | `127.0.0.1` | All | Redis auth server hostname |
| `jmqx.auth.redis.port` | `6379` | All | Redis auth server port |
| `jmqx.auth.redis.password` | `""` | All | Redis auth password |
| `jmqx.auth.redis.db` | `0` | All | Redis logical database index |
| `jmqx.auth.redis.keyPrefix` | `jmqx:auth` | All | Redis key prefix for credential records |
| `jmqx.auth.redis.timeoutMs` | `2000` | All | Redis command timeout (ms) |
| `jmqx.auth.mysql.url` | `jdbc:mysql://127.0.0.1:3306/jmqx` | All | MySQL JDBC connection URL |
| `jmqx.auth.mysql.user` | `root` | All | MySQL username |
| `jmqx.auth.mysql.password` | `""` | All | MySQL password |
| `jmqx.auth.mysql.query` | `SELECT password FROM mqtt_user WHERE username = ?` | All | Parameterized SQL query returning the password hash |
| `jmqx.auth.mysql.pool.minIdle` | `1` | All | Minimum idle MySQL pool connections |
| `jmqx.auth.mysql.pool.maxSize` | `8` | All | Maximum MySQL pool size |
| `jmqx.auth.mysql.pool.connectionTimeoutMs` | `3000` | All | Pool borrow timeout (ms) |
| `jmqx.auth.mysql.pool.idleTimeoutMs` | `60000` | All | Idle connection eviction timeout (ms) |
| `jmqx.auth.mysql.pool.maxLifetimeMs` | `600000` | All | Maximum connection lifetime (ms) |
| `jmqx.auth.postgresql.url` | `jdbc:postgresql://127.0.0.1:5432/jmqx` | All | PostgreSQL JDBC connection URL |
| `jmqx.auth.postgresql.user` | `postgres` | All | PostgreSQL username |
| `jmqx.auth.postgresql.password` | `""` | All | PostgreSQL password |
| `jmqx.auth.postgresql.query` | `SELECT password FROM mqtt_user WHERE username = ?` | All | Parameterized SQL query returning the password hash |
| `jmqx.auth.postgresql.pool.minIdle` | `1` | All | Minimum idle PostgreSQL pool connections |
| `jmqx.auth.postgresql.pool.maxSize` | `8` | All | Maximum PostgreSQL pool size |
| `jmqx.auth.postgresql.pool.connectionTimeoutMs` | `3000` | All | Pool borrow timeout (ms) |
| `jmqx.auth.postgresql.pool.idleTimeoutMs` | `60000` | All | Idle connection eviction timeout (ms) |
| `jmqx.auth.postgresql.pool.maxLifetimeMs` | `600000` | All | Maximum connection lifetime (ms) |

---

## 6. `config/security-acl.yaml` (ACL Authorization Chain & Backends) {#cfg-acl}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.acl.chain` | `""` | All | Comma-separated ordered ACL chain (empty = allow all). See [Authorization](../features/authorization.md) |
| `jmqx.acl.defaultAllow` | `false` | All | Fallback decision when no ACL rule or provider matches |
| `jmqx.acl.cacheMillis` | `60000` | All | Positive/negative ACL cache TTL in milliseconds |
| `jmqx.acl.http.url` | `http://127.0.0.1:8080/acl/check` | All | HTTP ACL backend URL |
| `jmqx.acl.http.timeoutMs` | `2000` | All | HTTP ACL request timeout (ms) |
| `jmqx.acl.http.bodyTemplate` | `{"clientId":"${clientId}","username":"${username}","topic":"${topic}","action":"${action}"}` | All | Request JSON template supporting `${clientId}`, `${username}`, `${topic}`, `${action}` (multiline YAML) |
| `jmqx.acl.redis.host` | `127.0.0.1` | All | Redis ACL server hostname |
| `jmqx.acl.redis.port` | `6379` | All | Redis ACL server port |
| `jmqx.acl.redis.password` | `""` | All | Redis ACL password |
| `jmqx.acl.redis.db` | `0` | All | Redis logical database index |
| `jmqx.acl.redis.keyPrefix` | `jmqx:acl` | All | Redis key prefix for ACL lookup entries |
| `jmqx.acl.redis.timeoutMs` | `2000` | All | Redis ACL command timeout (ms) |
| `jmqx.acl.file.path` | `acl-rules.txt` | All | Path to the file-based ACL ruleset |

---

## 7. `config/rules.yaml` (Declarative SQL Rule Engine) {#cfg-rules}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.rules.enabled` | `true` | All | Globally enable or disable the SQL rule engine |
| `jmqx.rules.definitions` | `[]` | All | List of declarative rule objects (`id`, `sql`, `enabled`, `sinks[]`). Supported sink `type` values: `republish`, `webhook`, `kafka`, `jdbc` (plus SPI sinks). See [Rule Engine](../features/rule-engine.md) |
| `jmqx.rules.file` *(JVM `-D`)* | *(empty)* | All | External YAML rules file path loaded in addition to classpath `config/rules.yaml` |

---

## 8. `config/bridge.yaml` (Outbound Message Bridges) {#cfg-bridge}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.bridge.enabled` | `false` | All | Globally enable or disable the outbound bridge pipeline. See [Data Integration](../features/data-integration.md) |
| `jmqx.bridge.types` | `kafka,rocketmq,mysql` | All | Comma-separated active bridge targets (`kafka`, `rocketmq`, `mysql`) |
| `jmqx.bridge.topicFilters` | `""` | All | Global MQTT source topic filters (empty = all non-dashboard topics) |
| `jmqx.bridge.async.enabled` | `true` | All | Enable async bridge worker pipeline |
| `jmqx.bridge.async.queueCapacity` | `10000` | All | Bounded capacity of the bridge dispatch queue |
| `jmqx.bridge.async.workerCount` | `1` | All | Background worker threads flushing bridged messages |
| `jmqx.bridge.kafka.bootstrapServers` | `127.0.0.1:9092` | All | Kafka bootstrap broker list |
| `jmqx.bridge.kafka.topic` | `jmqx-messages` | All | Target Kafka topic |
| `jmqx.bridge.kafka.sourceTopicFilters` | `""` | All | Optional per-sink MQTT topic filter override |
| `jmqx.bridge.kafka.acks` | `"1"` | All | Kafka producer `acks` setting |
| `jmqx.bridge.kafka.clientId` | `jmqx-bridge` | All | Kafka producer `client.id` |
| `jmqx.bridge.kafka.compressionType` | `none` | All | Kafka producer compression codec (`none`, `gzip`, `snappy`, `lz4`, `zstd`) |
| `jmqx.bridge.rocketmq.nameServer` | `127.0.0.1:9876` | All | RocketMQ NameServer endpoint |
| `jmqx.bridge.rocketmq.producerGroup` | `jmqx-bridge-group` | All | RocketMQ producer group name |
| `jmqx.bridge.rocketmq.topic` | `JMQX_MESSAGES` | All | Target RocketMQ topic |
| `jmqx.bridge.rocketmq.sourceTopicFilters` | `""` | All | Optional per-sink MQTT topic filter override |
| `jmqx.bridge.rocketmq.syncSend` | `false` | All | Use synchronous send instead of async send |
| `jmqx.bridge.rocketmq.timeoutMs` | `3000` | All | RocketMQ send timeout (ms) |
| `jmqx.bridge.mysql.driver` | `""` | All | Optional explicit JDBC driver class name |
| `jmqx.bridge.mysql.url` | `jdbc:mysql://127.0.0.1:3306/jmqx` | All | MySQL JDBC connection URL |
| `jmqx.bridge.mysql.user` | `root` | All | MySQL username |
| `jmqx.bridge.mysql.password` | `""` | All | MySQL password |
| `jmqx.bridge.mysql.table` | `jmqx_bridge_message` | All | Target MySQL table name |
| `jmqx.bridge.mysql.sourceTopicFilters` | `""` | All | Optional per-sink MQTT topic filter override |
| `jmqx.bridge.mysql.autoCreateTable` | `true` | All | Automatically create the target table if missing |
| `jmqx.bridge.mysql.pool.minIdle` | `1` | All | Minimum idle MySQL pool connections |
| `jmqx.bridge.mysql.pool.maxSize` | `8` | All | Maximum MySQL pool size |
| `jmqx.bridge.mysql.pool.connectionTimeoutMs` | `3000` | All | Pool borrow timeout (ms) |
| `jmqx.bridge.mysql.pool.idleTimeoutMs` | `60000` | All | Idle connection eviction timeout (ms) |
| `jmqx.bridge.mysql.pool.maxLifetimeMs` | `600000` | All | Maximum connection lifetime (ms) |

---

## 9. `config/admin.yaml` (Admin Console, Auth, TLS & Node Sync) {#cfg-admin}

| Key | Default | Scope | Description |
| --- | --- | --- | --- |
| `jmqx.admin.auth.username` | `admin` | All | Initial administrator username |
| `jmqx.admin.auth.password` | `public` *(auto-rotated on first start)* | All | First-start bootstrap password only. Leaving `public` generates a random password printed once to logs; afterwards the persisted password wins |
| `jmqx.admin.auth.role` | `super_admin` | All | Default administrator role |
| `jmqx.admin.enabled` | `false` | All | Enable broker → centralized admin data sync |
| `jmqx.admin.url` | `http://127.0.0.1:18081` | All | Centralized admin receiver URL (point all nodes here for cluster-wide overview) |
| `jmqx.admin.clusterId` | `default` | All | Cluster identifier reported to the admin panel |
| `jmqx.admin.nodeIp` | `""` | All | Optional fixed node IP for reporting (empty = auto-detect) |
| `jmqx.admin.http.connectTimeoutMs` | `1500` | All | Connect timeout (ms) for broker → admin HTTP calls |
| `jmqx.admin.http.requestTimeoutMs` | `3000` | All | Request timeout (ms) for broker → admin HTTP calls |
| `jmqx.admin.metrics.intervalMs` | `5000` | All | Periodic metrics push cadence (ms) |
| `jmqx.admin.dashboard.publishIntervalMs` | `2000` | All | Periodic dashboard snapshot publish cadence (ms) |
| `jmqx.admin.panel.enabled` | `true` | All | Enable embedded Admin Console HTTP server in `jmqx-app` |
| `jmqx.admin.panel.host` | `127.0.0.1` | All | Console bind host (loopback by default; Docker/Helm explicitly set `0.0.0.0`) |
| `jmqx.admin.panel.port` | `18081` | All | Console, REST API v2, `/readyz`, and `/metrics` port |
| `jmqx.admin.panel.basePath` | `/admin` | All | URL base path for the embedded console UI |
| `jmqx.admin.panel.backendUrl` | `http://127.0.0.1:18080` | All | Legacy upstream backend URL |
| `jmqx.admin.panel.tls.enabled` | `false` | All | Enable HTTPS for the Admin Console port |
| `jmqx.admin.panel.tls.certChainFile` | `""` | All | PEM certificate chain path for console TLS |
| `jmqx.admin.panel.tls.privateKeyFile` | `""` | All | PEM private key path for console TLS |
| `jmqx.admin.panel.tls.privateKeyPassword` | `""` | All | Optional password for console TLS private key |
| `jmqx.admin.panel.session.idleTimeoutSeconds` | `1800` | All | Opaque Bearer token idle timeout (seconds); tokens live in memory only |
| `jmqx.admin.panel.session.absoluteTimeoutSeconds` | `43200` | All | Maximum Bearer session lifetime (seconds) |
| `jmqx.admin.panel.session.maxSessions` | `100` | All | Maximum concurrent console sessions |
| `jmqx.admin.panel.login.maxFailures` | `5` | All | Failed login threshold before per-client lockout (includes HTTP Basic) |
| `jmqx.admin.panel.login.windowSeconds` | `60` | All | Failure counting window (seconds) |
| `jmqx.admin.panel.login.baseLockSeconds` | `30` | All | Initial lockout duration (seconds) |
| `jmqx.admin.panel.login.maxLockSeconds` | `600` | All | Maximum exponential lockout duration (seconds) |
| `jmqx.admin.panel.internalToken` | `""` | All | Shared secret header (`X-Jmqx-Internal-Token`) for `/api/v1/internal/*` node-to-node reporting (blank disables token auth) |
| `jmqx.admin.panel.maxRequestBodyBytes` | `1048576` | All | Maximum HTTP request body size (`1 MiB`; larger returns HTTP `413`) |
| `jmqx.admin.panel.persistence.enabled` | `true` | All | Persist admin state (credentials, auth/ACL chains, clusters) in local RocksDB |
| `jmqx.admin.panel.persistence.rocksdb.path` | `data/admin-state-rocksdb` | All | Local directory for the embedded admin state RocksDB store |

:::tip Verify active configuration
For runtime inspection and safe dynamic updates without restarting nodes, use the [Admin Console](../deployment-and-ops/admin-console.md) or query the endpoints documented in the [REST API Reference](/api).
:::
