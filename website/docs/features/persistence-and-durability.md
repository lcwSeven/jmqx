---
sidebar_position: 3
title: "Persistence & Durability"
description: "Unified embedded RocksDB storage with 9 shared column families, configurable durability modes, per-clientId ordered async writes, failure observability, and backup/restore procedures."
---

JMQX persists durable broker state inside a **single unified embedded RocksDB engine** (`UnifiedRocksDbEngine`) rather than opening separate databases per subsystem. All **9 column families** share one LRU block cache, one write buffer manager, and one bloom filter—eliminating memory and file-descriptor fragmentation while supporting LZ4 compression across levels.

## Storage Architecture {#architecture}

```mermaid
flowchart LR
  subgraph HotPath["Netty Protocol Threads"]
    P1["QoS 1/2 PUBLISH & PUBACK"]
    P2["Will / Session / Retained"]
    P3["SQL Rules & Built-in Users"]
  end

  subgraph AsyncExec["AsyncStoreExecutor (jmqx.storage.async.*)"]
    direction TB
    Router["Hash(clientId) % workerCount<br/>(unkeyed: round-robin)"]
    Q0["Worker-0 Queue (20,000)<br/>drain batch <= 256"]
    Q1["Worker-1 Queue (20,000)<br/>drain batch <= 256"]
    Router --> Q0
    Router --> Q1
  end

  subgraph Engine["UnifiedRocksDbEngine (data/jmqx-rocksdb)"]
    direction TB
    Shared["Shared: 64 MiB Block Cache · 64 MiB Write Buffer · 10-bit Bloom Filter · LZ4"]
    CFs["9 Column Families:<br/>default · cf_retained · cf_qos1 · cf_qos2<br/>cf_will · cf_mqueue · cf_session · cf_admin · cf_builtin_auth"]
  end

  P1 --> Router
  P2 --> Engine
  P3 --> Engine
  Q0 --> Engine
  Q1 --> Engine
```

### Column Family Layout

| Column Family | Stored State |
| --- | --- |
| `default` | Reserved RocksDB default column family. |
| `cf_retained` | Retained MQTT messages and expiry metadata. |
| `cf_qos1` | QoS 1 outbound inflight records. |
| `cf_qos2` | QoS 2 inbound and outbound inflight state. |
| `cf_will` | Persisted Last Will messages (v1/v2 records including MQTT 5 `willDelay` and `messageExpiry`). |
| `cf_mqueue` | Offline message queues for persistent sessions. |
| `cf_session` | Persistent session snapshots and MQTT 5 subscription options. |
| `cf_admin` | Embedded admin/broker state such as SQL rules stored in the broker engine. |
| `cf_builtin_auth` | Built-in database user credentials. |

:::note Admin Panel Store & Legacy Standalone Paths
The embedded admin console keeps its own RocksDB state directory at `jmqx.admin.panel.persistence.rocksdb.path` (default `data/admin-state-rocksdb`). Legacy per-store paths (`data/retained-rocksdb`, `data/qos1-inflight-rocksdb`, `data/qos2-inflight-rocksdb`, `data/will-rocksdb`) are only used if the unified engine is not provided.
:::

## Durability Modes & Async Write Pipeline {#durability-and-async}

### Durability Modes

Set `jmqx.storage.durability` to trade tail latency against crash-durability guarantees:

| Mode | Behavior | Recommended Role |
| --- | --- | --- |
| `memory_first` | Keeps QoS inflight and Will state in memory for minimum latency and maximum throughput. | Stateless **Replicant** edge nodes behind a load balancer. |
| `balanced` *(default)* | Writes to RocksDB WAL **without** calling `fsync` on every write. Survives process crashes; small window on sudden OS/power loss. | General-purpose single-node and **Core** clusters. |
| `strict` | Writes to RocksDB WAL **with** `fsync` on every write. Strongest durability with higher disk I/O latency. | Compliance workloads requiring zero-loss guarantees on power loss. |

### Per-`clientId` Ordered Async Write Pipeline

To prevent disk I/O from stalling Netty event loops, QoS 1 (`jmqx-qos1-store`), QoS 2 (`jmqx-qos2-store`), and Will (`jmqx-will-store`) writes flow through `AsyncStoreExecutor`:

- Bounded queues per worker (`queueCapacity`, default `20000`, minimum `1024`).
- Each worker drains up to `256` tasks per batch loop.
- **Per-`clientId` fixed worker affinity**: Keyed operations hash `clientId` with `Math.floorMod(key.hashCode(), queues.size())`. Every write and delete for a given client executes on the **same worker thread in submission order**. Without this affinity, a `PUBACK` removal could overtake the earlier save on another worker—resurrecting acknowledged inflight records or dropping active ones early.
- Unkeyed tasks spread round-robin across workers.
- If a queue stays full past `enqueueTimeoutMs` (default `2` ms), submission returns `false` rather than blocking the protocol thread indefinitely.

### Failure Observability (`jmqx_storage_rocksdb_write_failures`)

Because an already-acknowledged publish is not retroactively un-acknowledged on disk error, a failing disk can otherwise hide in log noise. JMQX tracks every failed RocksDB write in `RocksDbWriteFailures`:

- Exported as the Prometheus gauge `jmqx_storage_rocksdb_write_failures` (`jmqx.storage.rocksdb.write_failures` in Micrometer).
- Logs at `SEVERE` on the **1st failure** and then on **every 100th failure** thereafter:
  `[STORAGE][ROCKSDB] write failed store=..., operation=..., failuresSoFar=... (acknowledged data may not be durable)`.

## Configuration Reference {#configuration}

```yaml title="config/retained.yaml"
jmqx:
  # Unified single RocksDB engine (9 column families sharing block cache & write buffer).
  storage:
    rocksdb:
      path: data/jmqx-rocksdb
    # Durability mode: strict (fsync), balanced (WAL without fsync, default), memory_first (in-memory QoS/Will).
    durability: balanced
    async:
      enabled: true
      queueCapacity: 20000
      workerCount: 2
      enqueueTimeoutMs: 2
```

| Parameter | Type | Default | Description |
| --- | --- | --- | --- |
| `jmqx.storage.rocksdb.path` | `string` | `data/jmqx-rocksdb` | Directory for the unified RocksDB database. |
| `jmqx.storage.durability` | `enum` | `balanced` | One of `memory_first`, `balanced`, or `strict`. |
| `jmqx.storage.async.enabled` | `boolean` | `true` | Enables bounded async worker queues for QoS/Will persistence. |
| `jmqx.storage.async.queueCapacity` | `int` | `20000` | Per-worker bounded queue size (floor `1024`). |
| `jmqx.storage.async.workerCount` | `int` | `2` | Fixed worker threads owning hashed `clientId` shards. |
| `jmqx.storage.async.enqueueTimeoutMs` | `long` | `2` | Max wait (ms) to enqueue when a worker queue is full (`0` = non-blocking offer). |

## Backup & Restore Operations {#backup-restore}

### Cold Backup (Recommended, Guaranteed Consistency)

Stop the node cleanly so RocksDB flushes memtables and releases the file lock, then archive both state directories together with a checksum:

```bash
# 1. Stop the JMQX node gracefully
systemctl stop jmqx   # or stop the container / process

# 2. Archive broker RocksDB and admin state RocksDB
BACKUP_TS=$(date -u +%Y%m%dT%H%M%SZ)
tar -czf "jmqx-backup-${BACKUP_TS}.tar.gz" \
  data/jmqx-rocksdb \
  data/admin-state-rocksdb
sha256sum "jmqx-backup-${BACKUP_TS}.tar.gz" > "jmqx-backup-${BACKUP_TS}.sha256"

# 3. Restart the node
systemctl start jmqx
```

### Restore Procedure

```bash
# 1. Stop the JMQX node
systemctl stop jmqx

# 2. Verify checksum before touching live data
sha256sum -c "jmqx-backup-${BACKUP_TS}.sha256"

# 3. Preserve old directories aside, then extract
mv data/jmqx-rocksdb "data/jmqx-rocksdb.prev.${BACKUP_TS}"
mv data/admin-state-rocksdb "data/admin-state-rocksdb.prev.${BACKUP_TS}"
tar -xzf "jmqx-backup-${BACKUP_TS}.tar.gz"

# 4. Restart and verify logs + metrics
systemctl start jmqx
```

### Snapshot Backup (Online Storage Volumes)

On cloud block storage or filesystems supporting atomic copy-on-write snapshots (EBS snapshots, ZFS, LVM, CSI VolumeSnapshots), trigger a filesystem snapshot of the volume backing `data/jmqx-rocksdb`. Because `strict` and `balanced` modes maintain the WAL, a point-in-time block snapshot replays cleanly on recovery—avoid running `cp -r` on a live RocksDB directory, as SST files can be compacted mid-copy.

## Production Gotchas & Related Docs {#gotchas}

- **Single-process lock (`LOCK: No locks available`)**: RocksDB enforces exclusive single-process ownership via `LOCK`. Starting a second JMQX process against the same `data/jmqx-rocksdb` path—or placing RocksDB on NFS / network mounts that lack POSIX locking—fails startup with `LOCK: No locks available`. Always mount dedicated local SSD/NVMe or block-attached volumes (PVC with `ReadWriteOnce`).
- **Disk-full monitoring**: Alert immediately on `jmqx_storage_rocksdb_write_failures > 0` or `increase(jmqx_storage_rocksdb_write_failures[1m]) > 0`. Do not wait for user reports of missing retained or offline messages.
- **Keep `workerCount` modest**: Increasing `jmqx.storage.async.workerCount` beyond `2`–`4` rarely speeds up a single RocksDB instance because writes serialize on the WAL/memtable mutex; tune disk IOPS and `durability` mode first.
- **Core vs Replicant sizing**: Pair `balanced`/`strict` on Core nodes with `memory_first` on Replicant edge nodes (see [Cluster Topology](../domain-model/cluster-topology.md)).

**Related docs:** [Client & Session](../domain-model/client-and-session.md) · [Message & QoS](../domain-model/message-and-qos.md) · [Cluster Topology](../domain-model/cluster-topology.md) · [Retained & Will](./retained-and-will.md) · [Failure Drills](../deployment-and-ops/failure-drills.md) · [Observability & Console](../deployment-and-ops/observability-and-console.md)
