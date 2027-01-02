---
sidebar_position: 2
title: "消息持久化与离线会话"
description: "JMQX 内置本地持久化存储，无需部署外部数据库即可在重启后保留离线消息、持久会话、QoS 状态、保留消息、遗嘱消息、SQL 规则和内置用户凭据。"
---

JMQX 内置本地持久化存储，无需部署外部数据库即可在重启后保留离线消息、持久会话、QoS 状态、保留消息、遗嘱消息、SQL 规则和内置用户凭据。

## 自动持久化的数据与本地存储目录 {#st-unified}

在默认的 `balanced` 耐久性模式下，以下数据会自动写入节点本地数据目录并在进程重启后恢复，运维无需额外部署数据库：

- **离线消息队列**：持久会话客户端断线期间收到的未过期消息。
- **持久会话与订阅关系**：客户端的订阅列表以及完整的 MQTT 5.0 订阅选项（NL / RAP / RH / Subscription Identifier）。
- **QoS 1 / 2 在途状态**：尚未完成确认握手的出站/入站消息状态，避免重启后丢失或误重复。
- **保留消息（Retained）**：每个主题最新一条带 `retain=true` 的消息及其过期时间。
- **遗嘱消息（Will）**：启用 `jmqx.will.persist.enabled=true`（默认）时保存的设备遗嘱及其延迟/过期参数。
- **SQL 规则定义**：通过控制台或 API 创建的规则会在重启后自动加载生效。
- **内置认证用户**：内置用户名与加密后的凭据数据。

所有数据集中存放在同一个本地目录中，默认路径为 `data/jmqx-rocksdb`，可通过启动参数或 YAML 配置 `jmqx.storage.rocksdb.path` 修改。

## Clean Start 与会话过期策略 {#st-cfs}

设备断线或 Broker 重启后，是否保留订阅和离线消息取决于连接参数：

| 连接设置 | 断开 / 重启后的行为 | 适用设备 |
| --- | --- | --- |
| `cleanStart=true` 且 `sessionExpiry=0` | 不保留历史会话与离线消息；重连时自动清空该客户端之前的订阅与积压消息，`CONNACK` 返回 `sessionPresent=false` | 只关心实时数据的仪表盘、临时调试客户端 |
| `cleanStart=false` 且 `sessionExpiry > 0`（有限秒数） | 断开后继续保留订阅并在限定时间内缓存离线消息；期限内重连返回 `sessionPresent=true` 并按序补发未过期消息，到期未连则自动清理 | 偶发断网的网关、需要省电休眠的传感器 |
| `cleanStart=false` 且 `sessionExpiry=0xFFFFFFFF` | 会话永不过期（MQTT 3.1.1 下等效于 `cleanSession=false`），直到客户端以 `cleanStart=true` 重连或管理员主动清理 | 绝不能漏掉下行指令的关键控制器 |

:::tip[MQTT 5.0 推荐做法]
避免为大量一次性或随时可能下线的设备设置永不过期会话。建议为持久会话设置合理的 `Session Expiry Interval`（例如 1 小时或 24 小时），防止僵尸客户端长期占用磁盘空间。
:::

## 选择耐久性模式（`jmqx.storage.durability`） {#st-durability}

JMQX 提供三档耐久性模式，帮助你在吞吐性能与断电安全之间做权衡（不区分大小写）：

| 模式 | 落盘行为 | 吞吐 vs. 断电安全 | 推荐场景 |
| --- | --- | --- | --- |
| `memory_first` | 跳过非关键磁盘写入；QoS 1/2、遗嘱、离线队列与会话仅保存在内存中 | 最高吞吐、最低延迟；进程重启或断电会丢失上述内存状态 | 无状态 Replicant 接入节点、极限性能压测 |
| `balanced`（默认） | 异步写入本地持久化存储，不强制每次写入立即刷盘 | 兼顾高吞吐与重启安全；正常重启不丢数据，仅在整机突然断电时可能丢失极短时间窗内的最新写入 | 绝大多数生产 Core 节点与单机部署 |
| `strict` | 每次写入都强制同步落盘 | 最高断电安全性，写延迟相对更高、吞吐较低 | 金融、政企、强合规等零容忍丢失场景 |

除耐久性模式外，还可以通过 `jmqx.storage.async.*` 调整异步持久化写队列的缓冲能力：

- `jmqx.storage.async.enabled`（默认 `true`）：是否异步提交非关键持久化写入。
- `jmqx.storage.async.queueCapacity`（默认 `20000`）：异步写队列最大待处理任务数。
- `jmqx.storage.async.workerCount`（默认 `2`）：后台写盘工作线程数。
- `jmqx.storage.async.enqueueTimeoutMs`（默认 `2`）：队列满时的短暂等待上限（毫秒）。

## 离线消息队列、容量保护与目录备份 {#st-mqueue}

### 离线队列容量与溢出策略

每个持久会话都拥有独立的离线与流控缓冲队列，默认上限为 **`1000` 条消息**。当设备长期离线或消费过慢导致队列已满时，默认采用 **`DROP_OLDEST`**（丢弃最旧消息并保留最新数据），系统内部同时支持 `DROP_NEWEST`（丢弃新消息）和 `DISCONNECT`（断开连接）。设备以 `cleanStart=false` 重连后，Broker 会先跳过并清理已过期的消息，再按 `Receive Maximum` 窗口平滑补发积压消息，避免瞬间压垮客户端。

### 数据目录备份与恢复

备份或迁移单机节点的数据时，直接围绕 `jmqx.storage.rocksdb.path`（默认 `data/jmqx-rocksdb`）操作即可：

1. **先停机或挂载只读快照**：停止 JMQX 进程（确保内存缓冲刷盘并释放目录锁），或在文件系统/云盘层创建一致性快照。
2. **归档整个数据目录**：完整拷贝目录内全部文件，不要只拷单个子文件。
3. **确保单进程独占**：恢复到新节点或容器时，每个节点必须挂载独立的数据目录或 PVC，不要让多个 JMQX 实例同时指向同一个目录。

```bash title="bash（停机后备份本地数据目录）"
# 1. 优雅停止 JMQX 进程
# 2. 打包数据目录（以默认路径为例）
tar -czf jmqx-data-backup-$(date +%Y%m%d-%H%M%S).tar.gz -C data jmqx-rocksdb

# 3. 恢复时解压到目标节点的独立数据目录后启动
mkdir -p /opt/jmqx/data
tar -xzf jmqx-data-backup-20270101-000000.tar.gz -C /opt/jmqx/data
java -Djmqx.storage.rocksdb.path=/opt/jmqx/data/jmqx-rocksdb \
     -Djmqx.storage.durability=balanced \
     -jar jmqx-app/target/jmqx-app.jar
```
