---
sidebar_position: 3
title: "持久化与耐久性"
description: "统一嵌入式 RocksDB 引擎（9 个共享列族）、三档耐久性模式、按 clientId 绑定固定线程的有序异步写入管线、写入失败监控以及冷备/快照恢复流程。"
---

JMQX 使用**单一统一嵌入式 RocksDB 引擎**（`UnifiedRocksDbEngine`）持久化核心运行状态，而不是为每个子系统单独开启一个数据库实例。全部 **9 个列族**共享同一份 LRU Block Cache、Write Buffer Manager 和 Bloom Filter，并默认开启 LZ4 压缩，显著消除内存与文件描述符碎片。

## 存储架构 {#architecture}

```mermaid
flowchart LR
  subgraph HotPath["Netty 协议线程"]
    P1["QoS 1/2 PUBLISH 与 PUBACK"]
    P2["遗嘱 / 会话 / 保留消息"]
    P3["SQL 规则与内置用户"]
  end

  subgraph AsyncExec["AsyncStoreExecutor（jmqx.storage.async.*）"]
    direction TB
    Router["Hash(clientId) % workerCount<br/>（无键任务：轮询）"]
    Q0["Worker-0 队列（20,000）<br/>单批排空 <= 256"]
    Q1["Worker-1 队列（20,000）<br/>单批排空 <= 256"]
    Router --> Q0
    Router --> Q1
  end

  subgraph Engine["UnifiedRocksDbEngine（data/jmqx-rocksdb）"]
    direction TB
    Shared["共享资源：64 MiB Block Cache · 64 MiB Write Buffer · 10-bit Bloom Filter · LZ4"]
    CFs["9 个列族：<br/>default · cf_retained · cf_qos1 · cf_qos2<br/>cf_will · cf_mqueue · cf_session · cf_admin · cf_builtin_auth"]
  end

  P1 --> Router
  P2 --> Engine
  P3 --> Engine
  Q0 --> Engine
  Q1 --> Engine
```

### 列族划分

| 列族名称 | 持久化数据 |
| --- | --- |
| `default` | RocksDB 默认保留列族。 |
| `cf_retained` | MQTT 保留消息与过期元数据。 |
| `cf_qos1` | QoS 1 出站飞行中（inflight）记录。 |
| `cf_qos2` | QoS 2 入站与出站飞行中状态。 |
| `cf_will` | 遗嘱消息（兼容 v1/v2 记录格式，含 MQTT 5 `willDelay` 与 `messageExpiry`）。 |
| `cf_mqueue` | 持久会话离线消息队列。 |
| `cf_session` | 持久会话快照与 MQTT 5 订阅选项。 |
| `cf_admin` | Broker 引擎内的管理状态（如 SQL 规则）。 |
| `cf_builtin_auth` | 内置数据库用户凭据。 |

:::note 管理面板存储与历史独立路径说明
嵌入式管理面板拥有独立的 RocksDB 状态目录 `jmqx.admin.panel.persistence.rocksdb.path`（默认 `data/admin-state-rocksdb`）。历史独立路径（`data/retained-rocksdb`、`data/qos1-inflight-rocksdb`、`data/qos2-inflight-rocksdb`、`data/will-rocksdb`）仅在未提供统一引擎时才会使用。
:::

## 耐久性模式与异步写入管线 {#durability-and-async}

### 三档耐久性模式

通过 `jmqx.storage.durability` 在尾延迟与崩溃持久性之间按角色权衡：

| 模式 | 行为特征 | 推荐节点角色 |
| --- | --- | --- |
| `memory_first` | QoS inflight 与遗嘱状态仅保存在内存中，延迟最低、吞吐最高。 | 负载均衡器后的无状态 **Replicant** 边缘节点。 |
| `balanced` *（默认）* | 写入 RocksDB WAL，但不逐次调用 `fsync`。进程崩溃不丢数据；操作系统/掉电瞬间存在极小窗口。 | 常规单节点部署与 **Core** 集群。 |
| `strict` | 写入 RocksDB WAL 并每次调用 `fsync`。最强持久性保证，磁盘 I/O 延迟更高。 | 合规要求零丢失的金融/工业核心场景。 |

### 按 `clientId` 绑定固定工作线程的异步写入

为了避免磁盘 I/O 阻塞 Netty 事件循环，QoS 1（`jmqx-qos1-store`）、QoS 2（`jmqx-qos2-store`）与遗嘱（`jmqx-will-store`）持久化写入均经由 `AsyncStoreExecutor` 处理：

- 每个工作线程拥有独立的有界队列（`queueCapacity`，默认 `20000`，最小 `1024`）。
- 单次排空循环最多批量处理 `256` 个任务。
- **按 `clientId` 固定线程亲和性**：带键操作使用 `Math.floorMod(key.hashCode(), queues.size())` 哈希路由，确保同一客户端的所有写入与删除均由**同一工作线程按提交顺序执行**。若无此保障，`PUBACK` 的删除任务可能在另一线程上反超先提交的写入任务，导致已确认记录“复活”或活跃记录被提前丢弃。
- 无键任务按轮询方式分散至各工作线程。
- 队列持续满载超过 `enqueueTimeoutMs`（默认 `2` ms）时，`submit` 返回 `false`，避免无限阻塞协议线程。

### 写入失败可观测性（`jmqx_storage_rocksdb_write_failures`）

已经回复确认（`PUBACK`）的消息不会因后续磁盘写入失败而撤回，因此磁盘故障若无专门计数极易被淹没在日志噪声中。JMQX 通过 `RocksDbWriteFailures` 显式暴露写入故障：

- 导出为 Prometheus Gauge 指标 `jmqx_storage_rocksdb_write_failures`（Micrometer 名称 `jmqx.storage.rocksdb.write_failures`）。
- 在**第 1 次失败**以及之后**每满 100 次失败**时输出 `SEVERE` 级别日志：
  `[STORAGE][ROCKSDB] write failed store=..., operation=..., failuresSoFar=... (acknowledged data may not be durable)`。

## 配置参考 {#configuration}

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

| 参数 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `jmqx.storage.rocksdb.path` | `string` | `data/jmqx-rocksdb` | 统一 RocksDB 数据目录。 |
| `jmqx.storage.durability` | `enum` | `balanced` | 可选 `memory_first`、`balanced`、`strict`。 |
| `jmqx.storage.async.enabled` | `boolean` | `true` | 是否启用 QoS/遗嘱有界异步写入队列。 |
| `jmqx.storage.async.queueCapacity` | `int` | `20000` | 单个工作线程队列容量（最小 `1024`）。 |
| `jmqx.storage.async.workerCount` | `int` | `2` | 固定异步写入工作线程数（按 `clientId` 哈希分片）。 |
| `jmqx.storage.async.enqueueTimeoutMs` | `long` | `2` | 队列满时入队最大等待毫秒数（`0` 表示非阻塞 `offer`）。 |

## 备份与恢复操作 {#backup-restore}

### 冷备份（推荐，强一致）

先优雅停止节点使 RocksDB 刷写 memtable 并释放文件锁，再一并归档两个状态目录并生成校验和：

```bash
# 1. 优雅停止 JMQX 节点
systemctl stop jmqx   # 或停止容器 / 进程

# 2. 打包 Broker RocksDB 与管理面板 RocksDB 目录
BACKUP_TS=$(date -u +%Y%m%dT%H%M%SZ)
tar -czf "jmqx-backup-${BACKUP_TS}.tar.gz" \
  data/jmqx-rocksdb \
  data/admin-state-rocksdb
sha256sum "jmqx-backup-${BACKUP_TS}.tar.gz" > "jmqx-backup-${BACKUP_TS}.sha256"

# 3. 重启节点
systemctl start jmqx
```

### 恢复流程

```bash
# 1. 停止 JMQX 节点
systemctl stop jmqx

# 2. 校验备份包完整性
sha256sum -c "jmqx-backup-${BACKUP_TS}.sha256"

# 3. 备份旧目录后解压恢复
mv data/jmqx-rocksdb "data/jmqx-rocksdb.prev.${BACKUP_TS}"
mv data/admin-state-rocksdb "data/admin-state-rocksdb.prev.${BACKUP_TS}"
tar -xzf "jmqx-backup-${BACKUP_TS}.tar.gz"

# 4. 启动节点并检查日志与指标
systemctl start jmqx
```

### 快照备份（在线存储卷）

若底层使用支持原子写时复制快照的存储（如 EBS Snapshot、ZFS、LVM 或 Kubernetes CSI VolumeSnapshot），直接对 `data/jmqx-rocksdb` 所在数据卷创建快照即可。在 `balanced` 与 `strict` 模式下，RocksDB WAL 可保证崩溃一致性恢复；**切勿**对运行中的 RocksDB 目录直接执行 `cp -r`，否则可能因后台 compaction 拷贝到不一致的 SST 文件集合。

## 生产注意事项与相关文档 {#gotchas}

- **单进程独占锁（`LOCK: No locks available`）**：RocksDB 通过 `LOCK` 文件强制单进程独占。若两个 JMQX 进程指向同一个 `data/jmqx-rocksdb` 目录，或将数据目录挂载在不支持 POSIX 文件锁的 NFS/网络文件系统上，启动时会直接报错 `LOCK: No locks available`。请始终使用本地 SSD/NVMe 或块存储卷（Kubernetes `ReadWriteOnce` PVC）。
- **磁盘满/写入故障告警**：立即为 `jmqx_storage_rocksdb_write_failures > 0` 或 `increase(jmqx_storage_rocksdb_write_failures[1m]) > 0` 配置高优告警，不要等业务反馈保留消息或离线队列丢失后再排查。
- **合理控制 `workerCount`**：由于单个 RocksDB 实例的写入最终会在 WAL/memtable 锁上串行化，把 `workerCount` 调到超过 `2`–`4` 往往收益有限，应优先优化磁盘 IOPS 和 `durability` 档位。
- **Core 与 Replicant 差异化配置**：Core 节点建议使用 `balanced` / `strict`，Replicant 边缘节点建议使用 `memory_first`（详见 [集群拓扑](../domain-model/cluster-topology.md)）。

**相关文档：** [客户端与会话](../domain-model/client-and-session.md) · [消息与 QoS](../domain-model/message-and-qos.md) · [集群拓扑](../domain-model/cluster-topology.md) · [保留消息与遗嘱消息](./retained-and-will.md) · [故障演练](../deployment-and-ops/failure-drills.md) · [可观测性与控制台](../deployment-and-ops/observability-and-console.md)
