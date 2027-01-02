---
sidebar_position: 2
title: "Message Persistence & Offline Sessions"
description: "JMQX includes built-in embedded local storage—no external database required—so offline messages, persistent sessions, QoS delivery state, retained messages, wills, SQL rules, and built-in users survive restarts automatically."
---

JMQX includes built-in embedded local storage—no external database required—so offline messages, persistent sessions, QoS delivery state, retained messages, wills, SQL rules, and built-in users survive restarts automatically.

## What Persists Automatically & Local Data Directory {#st-unified}

With the default `balanced` durability mode, JMQX automatically saves the following data to disk and restores it on restart—no external database is needed:

- **Offline queued messages**: Unexpired messages buffered while a persistent-session client is disconnected.
- **Persistent sessions & subscriptions**: Saved subscriptions together with all MQTT 5.0 subscription options (NL / RAP / RH / Subscription Identifier).
- **QoS 1 / 2 in-flight state**: Pending outbound and inbound delivery states so acknowledgments survive broker restarts cleanly.
- **Retained messages**: The latest `retain=true` message per topic along with its expiry timestamp.
- **Last Will messages**: Registered device wills and their delay/expiry settings when `jmqx.will.persist.enabled=true` (default).
- **SQL rules**: Rules created via the admin console or API are automatically reloaded on startup.
- **Built-in user credentials**: Built-in usernames and hashed credentials.

All persisted data lives in one local directory, defaulting to `data/jmqx-rocksdb`. Override it with the `jmqx.storage.rocksdb.path` property.

## Clean Start & Session Expiry Behavior {#st-cfs}

How JMQX handles subscriptions and queued messages after a disconnect or restart depends on the client's connection flags:

| Connection Settings | Behavior After Disconnect / Restart | Best For |
| --- | --- | --- |
| `cleanStart=true`, `sessionExpiry=0` | No session or offline queue is kept. Reconnecting clears any prior subscriptions and backlog for that client, and `CONNACK` returns `sessionPresent=false` | Live dashboards and ephemeral debugging clients |
| `cleanStart=false`, `sessionExpiry > 0` (finite seconds) | Subscriptions stay active and offline messages queue until expiry. Reconnecting in time returns `sessionPresent=true` and drains unexpired messages in order; expired sessions are cleaned up automatically | Gateways on intermittent links and battery-powered sensors |
| `cleanStart=false`, `sessionExpiry=0xFFFFFFFF` | The session never expires (equivalent to `cleanSession=false` in MQTT 3.1.1) until the client reconnects with `cleanStart=true` or an operator clears it | Critical controllers that must never miss a command |

:::tip[MQTT 5.0 Best Practice]
Avoid setting infinite expiry on large fleets of temporary or replaceable devices. Use a practical `Session Expiry Interval` (such as 1 hour or 24 hours) so retired devices do not hold disk space indefinitely.
:::

## Choosing a Durability Mode (`jmqx.storage.durability`) {#st-durability}

Choose one of three durability modes (case-insensitive) to balance throughput against power-loss protection:

| Mode | Disk Write Behavior | Speed vs. Power-Loss Safety | Recommended Use Case |
| --- | --- | --- | --- |
| `memory_first` | Skips non-critical disk writes; QoS 1/2 state, wills, offline queues, and sessions remain in memory | Highest throughput and lowest latency; a restart or power loss drops that in-memory state | Stateless Replicant access nodes and peak-throughput benchmarks |
| `balanced` (default) | Writes asynchronously to local persistent storage without forcing a disk sync on every write | High throughput with restart safety; survives clean restarts, with only a brief window of exposure during sudden host power loss | Most production Core nodes and standalone deployments |
| `strict` | Forces every write to sync to disk immediately | Strongest power-loss safety, with higher write latency and lower throughput | Financial, government, or compliance workloads with strict durability requirements |

You can also tune the background persistence write queue with the `jmqx.storage.async.*` keys:

- `jmqx.storage.async.enabled` (default `true`): Enables asynchronous persistence for non-critical writes.
- `jmqx.storage.async.queueCapacity` (default `20000`): Maximum pending tasks allowed in the async write queue.
- `jmqx.storage.async.workerCount` (default `2`): Number of background writer threads.
- `jmqx.storage.async.enqueueTimeoutMs` (default `2`): Brief enqueue wait limit (milliseconds) when the queue is full.

## Offline Message Queue, Limits & Backup {#st-mqueue}

### Offline Queue Limits & Overflow Policy

Each persistent session gets a bounded offline and flow-control queue with a built-in default capacity of **`1000` messages**. When a queue fills up because a device stays offline or drains too slowly, the default policy is **`DROP_OLDEST`** (evict the oldest message to keep newer data); the core queue model also defines `DROP_NEWEST` and `DISCONNECT`. When the client reconnects with `cleanStart=false`, JMQX skips and removes expired messages first, then drains the backlog smoothly within the client's `Receive Maximum` window.

### Backing Up & Restoring the Data Directory

Back up or move a node's persisted state directly using the directory configured by `jmqx.storage.rocksdb.path` (default `data/jmqx-rocksdb`):

1. **Stop the broker or snapshot cleanly**: Shut down JMQX gracefully (to flush buffered writes and release the directory lock), or take an atomic filesystem/volume snapshot.
2. **Archive the full directory**: Copy every file inside the directory together rather than picking individual files.
3. **Keep one directory per node**: When restoring to a new host or container, give each JMQX instance its own dedicated directory or PVC—never share one directory across multiple running processes.

```bash title="bash (offline backup and restore of the data directory)"
# 1. Gracefully stop JMQX
# 2. Archive the data directory (using the default path)
tar -czf jmqx-data-backup-$(date +%Y%m%d-%H%M%S).tar.gz -C data jmqx-rocksdb

# 3. Restore into a dedicated directory on the target node and start
mkdir -p /opt/jmqx/data
tar -xzf jmqx-data-backup-20270101-000000.tar.gz -C /opt/jmqx/data
java -Djmqx.storage.rocksdb.path=/opt/jmqx/data/jmqx-rocksdb \
     -Djmqx.storage.durability=balanced \
     -jar jmqx-app/target/jmqx-app.jar
```
