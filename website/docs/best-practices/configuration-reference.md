---
sidebar_position: 2
title: "Complete Configuration Reference (All 9 YAML Files)"
description: "Precedence order: JVM -D > jmqx.yaml (override layer) > config/*.yaml (module defaults) > code defaults. Every key below is verified against the repository's default YAML files for production operations."
---

Precedence order: JVM -D > jmqx.yaml (override layer) > config/*.yaml (module defaults) > code defaults. Every key below is verified against the repository's default YAML files for production operations.

## 1. `config/broker.yaml` (Network, TLS & Rate Limiting) {#cfg-broker}

| Config Key | Default | Description |
| --- | --- | --- |
| `jmqx.transport.type` | `auto` | Network transport mode: `auto / io_uring / epoll / kqueue / nio` |
| `jmqx.broker.host` / `port` | `0.0.0.0` / `1883` | MQTT TCP bind address and port |
| `jmqx.broker.bossThreads` / `workerThreads` | `1` / `0` | Accept and I/O worker thread counts (`0` defaults to CPU×2) |
| `jmqx.broker.readerIdleSeconds` | `120` | Default read idle timeout (overridden by KeepAlive×1.5 once connected) |
| `jmqx.broker.maxQos` | `2` | Maximum QoS supported by the broker (0/1/2) |
| `jmqx.broker.publish.noLocalEnabled` | `false` | Broker-wide loopback suppression (not MQTT behaviour); the MQTT 5 No Local subscription option is honoured regardless of this switch |
| `jmqx.broker.maxSubscriptionsPerClient` | `1000` | Maximum subscriptions per client |
| `jmqx.broker.maxWillPayloadBytes` | `1048576` | Maximum Last Will payload size (1 MB) |
| `jmqx.broker.websocket.enabled` / `port` / `path` | `true` / `8083` / `/mqtt` | WebSocket listener toggle, port, and path |
| `jmqx.broker.mqtts.enabled` / `port` | `false` / `8883` | MQTTS (TLS) toggle and port |
| `jmqx.broker.wss.enabled` / `port` / `path` | `false` / `8084` / `/mqtt` | WSS (TLS) toggle, port, and path |
| `jmqx.broker.tls.certChainFile` / `privateKeyFile` | empty | Shared PEM certificate chain and private key paths for MQTTS/WSS |
| `jmqx.broker.rateLimit.clientId.enabled` / `perSecond` | `false` / `0` | Per-clientId publish rate limit (messages per second) |
| `jmqx.broker.rateLimit.ip.enabled` / `perSecond` | `false` / `0` | Per-IP publish rate limit (messages per second) |
| `jmqx.broker.rateLimit.publish.strategy` | `fixed_window` | Publish rate-limit algorithm: `fixed_window / sliding_window / token_bucket` |
| `jmqx.broker.rateLimit.connect.enabled` / `globalPerSecond` / `ipPerSecond` | `false` / `0` / `0` | Global and per-IP CONNECT rate limiting against reconnect storms |
| `jmqx.broker.rateLimit.cleanupIntervalSeconds` / `idleSeconds` | `60` / `300` | Stale rate-limit counter cleanup interval and idle threshold (seconds) |

## 2. `config/retained.yaml` & `shared.yaml` (Persistent Storage & Shared Subscriptions) {#cfg-storage}

| Config Key | Default | Description |
| --- | --- | --- |
| `jmqx.storage.rocksdb.path` | `data/jmqx-rocksdb` | Local directory for persistent broker storage |
| `jmqx.storage.durability` | `balanced` | Durability policy: `strict` (sync every write) / `balanced` (default) / `memory_first` (highest throughput) |
| `jmqx.storage.async.enabled` / `queueCapacity` / `workerCount` | `true` / `20000` / `2` | Async persistent write queue toggle, capacity, and worker threads |
| `jmqx.retained.enabled` | `true` | Enable Retained messages |
| `jmqx.retained.maxEntries` / `maxBytes` / `maxPayloadBytes` | `100000` / `256MB` / `1MB` | Retained entry count, total memory, and per-message payload limits |
| `jmqx.retained.overflowStrategy` | `evict_lru` | Overflow policy: `evict_lru` (evict least recently used) / `reject_new` (reject new writes) |
| `jmqx.will.persist.enabled` | `true` | Persist Last Will messages on disk across restarts |
| `jmqx.shared.maxSubscribersPerGroup` | `1000` | Maximum subscribers allowed per shared subscription group |
| `jmqx.shared.slowConsumerStrikeThreshold` | `3` | Consecutive backpressure strikes before removing a slow consumer |

## 3. `config/cluster.yaml` (Cluster, State Replication & Discovery) {#cfg-cluster}

| Config Key | Default | Description |
| --- | --- | --- |
| `jmqx.node.id` | `node-1` | Unique node ID within the cluster |
| `jmqx.cluster.role` | `core` | Node role: `core` (state and persistence) or `replicant` (client access and forwarding) |
| `jmqx.cluster.coreEndpoints` | `127.0.0.1:7800` | Core seed address list (supports `dns://service:port`) |
| `jmqx.cluster.core.bindHost` / `port` | `0.0.0.0` / `7800` | Core node cluster metadata bind address and port |
| `jmqx.cluster.netty.requestTimeoutMs` / `reconnectBackoffMs` | `3000` / `1000` | Inter-node request timeout and reconnect backoff (ms) |
| `jmqx.cluster.netty.ackBatchSize` / `ackFlushIntervalMs` | `64` / `200` | Incremental sync ACK batch size and flush interval (ms) |
| `jmqx.cluster.netty.replicantMaxInFlightEvents` / `PushBatchSize` | `2048` / `256` | Sync in-flight flow-control window and push batch limit |
| `jmqx.cluster.nodeDownCleanupDelayMs` | `15000` | Grace window before removing routes for a disconnected node (ms) |
| `jmqx.cluster.replay.maxEvents` | `200000` | Metadata catch-up buffer cap for reconnecting nodes |
| `jmqx.cluster.membership.enabled` / `heartbeatIntervalMs` / `leaseTtlMs` | `true` / `5000` / `15000` | Dynamic member discovery toggle, heartbeat interval, and lease TTL (ms) |
| `jmqx.cluster.message.bindHost` / `port` / `stripesPerPeer` | `0.0.0.0` / `7900` / `4` | Message forwarding listener; `stripesPerPeer` sets parallel connections opened to each peer node for message forwarding (ordered by topic) |
| `jmqx.cluster.dispatch.async.queueCapacity` / `workerCount` | `100000` / `4` | Cross-node async forwarding queue capacity and worker threads |
| `jmqx.cluster.raft.groupId` / `routeShards` / `sessionShards` | `jmqx-metadata` / `4` / `4` | Cluster state group ID and number of cluster state partitions for routing and session replication |
| `jmqx.cluster.raft.serverId` / `initialConf` | `127.0.0.1:17800` | Replication address and initial cluster members (must not be `0.0.0.0`) |
| `jmqx.cluster.raft.electionTimeoutMs` / `snapshotIntervalSecs` | `1000` / `1800` | Leader election timeout (ms) and compacted state machine snapshot / log truncation interval (seconds; set `0` to disable periodic snapshots) |

## 4. `security-*.yaml`, `bridge.yaml`, `rules.yaml` & `admin.yaml` {#cfg-sec-rules-admin}

| Config Key | Default | Description |
| --- | --- | --- |
| `jmqx.auth.chain` / `cacheMillis` | empty / `60000` | Authentication provider order and in-memory auth cache TTL (ms, cap 200k entries) |
| `jmqx.acl.chain` / `defaultAllow` / `cacheMillis` | empty / `false` / `60000` | ACL provider order, default fallback policy, and in-memory ACL cache TTL (ms, cap 500k entries) |
| `jmqx.bridge.enabled` / `types` | `false` / `kafka,rocketmq,mysql` | Legacy message bridge toggle and target types |
| `jmqx.rules.enabled` / `jmqx.rules.file` | `true` / empty | Rule engine toggle and external declarative YAML rules file path |
| `jmqx.admin.panel.enabled` / `port` / `basePath` | `true` / `18081` / `/admin` | Admin console, API v2, and `/metrics` endpoint; binds `127.0.0.1` by default (`jmqx.admin.panel.host`), HTTPS available via `jmqx.admin.panel.tls.enabled` |
| `jmqx.admin.auth.username` / `password` / `role` | `admin` / *generated on first start* / `super_admin` | Admin account; the password is generated and printed once on first start, or set via `jmqx.admin.auth.password` (first start only; afterwards the one changed in the console applies) |
