---
sidebar_position: 2
title: "基准测试、容量规划与系统调优"
description: "基于 JDK 25 + ZGC + 紧凑对象头的单机与集群容量估算表、Linux sysctl 与 ulimit 调优、与 docs/BENCHMARKS.md 逐字对齐的可复现压测报告，以及 jmqx-bench 全部 19 个 CLI 参数参考。"
---

MQTT Broker 的容量规划应当建立在可复现的实测数据之上，而非脱离环境的理论宣传值。本文提供 JDK 25 + ZGC 容量参考表、生产 Linux 内核参数、仓库真实可复现压测报告（与 `docs/BENCHMARKS.md` 逐字对齐），以及 `jmqx-bench` 全部 19 个 CLI 参数的完整说明。

## 1. 容量规划参考表（JDK 25 + ZGC + 紧凑对象头） {#bp-sizing}

在 Apple M3 / OpenJDK 26.0.1 环境下开启 `-XX:+UseZGC -XX:+UseCompactObjectHeaders` 时，10,000 个空闲 MQTT 连接的实测 Broker RSS 为 **`354.0 MiB`（约 `36.2 KiB/conn`）**。下表给出保守的初始估算规格，实际生产仍需结合载荷大小、TLS 终止开销、QoS 比例及规则引擎负载进行复测。

| 目标连接规模 | 推荐角色与持久化模式 | 单节点 CPU / 内存 | 关键 JVM / 系统参数 |
| --- | --- | --- | --- |
| 10 万连接 | Core 或 Replicant（`balanced`） | 4C / 8 GiB | `-Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders` |
| 30 万连接 | Replicant（`memory_first`） | 8C / 16 GiB | `-Xms8g -Xmx8g -XX:+UseZGC -XX:+UseCompactObjectHeaders` |
| 100 万+ 连接 | 3 Core + N Replicant 集群 | 8–16C / 16–32 GiB | 启用原生 `io_uring` / `epoll` + `nofile=2097152` + Core 挂载 SSD |

:::tip 预留堆外内存余量
JVM 堆（`-Xmx`）需容纳活跃订阅树、Retained 缓存（`jmqx.retained.maxBytes`，默认 `256 MiB`）、离线会话队列与 ZGC 分配余量；同时请在宿主机保留 **30%–40% 的非堆内存**，供 Netty 堆外 `ByteBuf` 内存池、RocksDB Block Cache/MemTable 及操作系统页缓存使用。
:::

Core 与 Replicant 的扩缩容配比请参见 [集群拓扑](../domain-model/cluster-topology.md) 与 [集群部署指南](../deployment-and-ops/cluster-deployment.md)。

## 2. Linux 内核参数与文件描述符调优 {#bp-linux}

每条 MQTT 连接都会占用一个 TCP Socket 文件描述符（以及内核态收发缓冲）。在高并发压测或上线前，请在 Linux 节点上应用如下配置：

```ini title="/etc/sysctl.d/99-jmqx.conf"
fs.file-max = 2097152
fs.nr_open = 2097152
net.core.somaxconn = 65535
net.ipv4.tcp_max_syn_backlog = 65535
net.ipv4.ip_local_port_range = 1024 65535
net.ipv4.tcp_tw_reuse = 1
net.ipv4.tcp_fin_timeout = 15
net.core.rmem_max = 16777216
net.core.wmem_max = 16777216
```

执行 `sudo sysctl --system` 使内核参数生效，并调高进程级文件描述符上限：

```ini title="/etc/security/limits.d/jmqx.conf"
* soft nofile 2097152
* hard nofile 2097152
```

在 Kubernetes 环境下，请通过容器运行时或 DaemonSet 设置 `nofile`，并在启动日志中确认已自动选中 `IO_URING` 或 `EPOLL`（也可通过 `-Djmqx.transport.type=io_uring` / `epoll` 显式指定）。参见 [Kubernetes 与 Helm 部署](../deployment-and-ops/kubernetes-and-helm.md)。

:::info[示例基线数据说明]
下文示例压测表格是在本地开发机上通过回环地址（`127.0.0.1`）测得，仅作为方法论参考。进行生产容量评估时，请务必在与目标硬件规格一致的独立 Linux 主机上运行 `./scripts/bench/run-reproducible-bench.sh` 进行实测。
:::

## 3. 真实可复现基准测试报告 {#reproducible-report}

以下全部数据与仓库 [`docs/BENCHMARKS.md`](https://github.com/lcwSeven/jmqx/blob/master/docs/BENCHMARKS.md) 保持逐字一致，由 [`scripts/bench/run-reproducible-bench.sh`](https://github.com/lcwSeven/jmqx/blob/master/scripts/bench/run-reproducible-bench.sh) 自动生成。

### 一键复现

```bash
./scripts/bench/run-reproducible-bench.sh
```

若已构建好 `jmqx-app.jar` 与 `jmqx-bench/target/bench.cp`，可跳过编译直接运行：

```bash
SKIP_BUILD=1 ./scripts/bench/run-reproducible-bench.sh
```

脚本会在隔离的回环端口（`11883` MQTT、`18083` WebSocket、`18181` Admin）拉起单节点 JMQX Fat JAR（`durability=balanced`，启用 RocksDB 与单节点 Raft，macOS 使用 KQueue / Linux 使用 `io_uring` 或 Epoll），依次执行全部四个 `jmqx-bench` 压测场景并记录端到端纳秒级延迟采样与 Broker RSS 内存，优雅停止后继续执行 fork 模式的 JMH `BrokerHotPathBenchmark`（`-f 1 -wi 2 -i 3`）。

### 测试环境

| 属性 | 配置值 |
| :--- | :--- |
| **日期（UTC）** | `2027-01-02T11:17:24Z` |
| **Git SHA（基线）** | `08894bb`（含 `jmqx-bench` 延迟/时长增强与 `RECEIVE_MAXIMUM` 互操作修复） |
| **操作系统 / 架构** | `Darwin 25.6.0 arm64`（Netty 传输层：`KQUEUE`） |
| **CPU** | `Apple M3`（8 核） |
| **内存** | `16 GiB` |
| **JDK** | `OpenJDK 26.0.1+8`（Azul Zulu，编译目标 `--release 25`） |
| **Broker JVM 参数** | `-Xms1g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders` |
| **压测端 JVM 参数** | `-Xms512m -Xmx1g -XX:+UseZGC` |
| **存储持久化模式** | `balanced`（统一 9 列族 RocksDB 引擎） |

:::note 方法论说明
JMQX Broker 与 `jmqx-bench` 压测端运行在**同一台 8 核笔记本**上并通过 `127.0.0.1` 回环通信，共享 CPU 与内存。在场景 2 与场景 3 中，建连爬坡和 `SUBACK` 注册与 20 秒统计窗口起始阶段存在重叠，因此 `recvPublish` 略低于 `publishSuccess`（部分早期消息发布时订阅尚未完成，另有少量消息在 20 秒截断时刻仍在途中）。场景 4（`1:20` 扇出）在约 20 ms 内完成建连，精确达到 `20.0×` 投递比（`49,750 → 995,000`）。单机回环数据应视为可复现基线，而非多机独享环境的峰值上限。
:::

### 端到端吞吐、延迟与内存占用

Broker 启动完成、客户端尚未接入时的基线 RSS：**`438.9 MiB`（`449,424 KiB`）**

| 场景 | 统计窗口 | 客户端数 | 目标发布速率 | 发布数（平均/s） | 投递数（平均/s） | 发布失败 / 错误 | P50 (ms) | P95 (ms) | P99 (ms) | Max (ms) | 结束时 Broker RSS |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **1. 空闲连接爬坡** | 15.02 s | 10,000 | 0 | 0 | 0 | 0 / 0 | — | — | — | — | **354.0 MiB** (~36.2 KiB/conn) |
| **2. QoS 0 点对点（1:1 精确，128 B）** | 20.03 s | 500 | 50,000/s | 957,510 (**47,815.7/s**) | 924,297 (**46,157.1/s**) | 0 / 0 | **9.51** | **16.47** | **20.98** | 366.49 | 945.4 MiB |
| **3. QoS 1 持久化 `balanced`（1:1 精确，128 B）** | 20.02 s | 500 | 15,000/s | 298,500 (**14,907.4/s**) | 296,813 (**14,823.2/s**) | 0 / 0 | **6.17** | **9.76** | **11.92** | 69.36 | 925.6 MiB |
| **4. QoS 0 1:20 扇出（通配符，128 B）** | 20.02 s | 20 | 2,500/s | 49,750 (**2,484.6/s**) | 995,000 (**49,692.0/s**) | 0 / 0 | **3.87** | **8.98** | **11.23** | 25.68 | 704.0 MiB |

- 随着 ZGC 回收启动期临时对象并归还未使用页，Broker RSS 从启动初期的 `438.9 MiB` 回落至 10,000 连接稳定后的 `354.0 MiB`。
- 端到端延迟通过在 128 字节 MQTT 载荷内嵌入 16 字节魔数 + `System.nanoTime()` 时间戳（`--measureLatency=true`），由 `LatencyTracker` 采样发布至接收差值得到。
- QoS 1 场景 3 实际压测了 `balanced` 持久化模式下的 RocksDB `cf_qos1_inflight` 写入链路，实现零错误与 `11.92 ms` P99 延迟（参见 [持久化与可靠性](../features/persistence-and-durability.md)）。

### JMH 热路径微基准测试（Fork JVM）

执行命令：

```bash
java -cp "jmqx-bench/target/classes:$(cat jmqx-bench/target/bench.cp)" \
  org.openjdk.jmh.Main BrokerHotPathBenchmark -f 1 -wi 2 -i 3
```

| 基准项 | 模式 | 迭代数 | 吞吐分数 | 误差（±99.9%） | 单位 |
| :--- | :---: | ---: | ---: | ---: | :---: |
| `BrokerHotPathBenchmark.topicMatcherExact` | thrpt | 3 | **159.703** | ±13.198 | ops/us |
| `BrokerHotPathBenchmark.topicMatcherWildcard` | thrpt | 3 | **37.045** | ±0.553 | ops/us |
| `BrokerHotPathBenchmark.subscriptionRegistryExact` | thrpt | 3 | **22.503** | ±1.009 | ops/us |
| `BrokerHotPathBenchmark.subscriptionRegistryWildcard` | thrpt | 3 | **15.848** | ±0.577 | ops/us |
| `BrokerHotPathBenchmark.ruleSqlEvaluate` | thrpt | 3 | **4.661** | ±2.143 | ops/us |

自动化 JMH 回归检测也会通过 [`.github/workflows/bench.yml`](https://github.com/lcwSeven/jmqx/blob/master/.github/workflows/bench.yml) 定时及手动触发运行。

## 4. `jmqx-bench` 全部 19 个 CLI 参数参考 {#bp-bench}

`jmqx-bench` 是仓库内置的 Netty MQTT 压测客户端。以下列出 `JmqxBenchApplication.BenchConfig` 解析的全部 **19** 个参数：

| # | 参数 | 默认值 | 说明 |
| ---: | --- | --- | --- |
| 1 | `--host` | `127.0.0.1` | 目标 Broker 主机名或 IP |
| 2 | `--port` | `1883` | 目标 Broker TCP 端口 |
| 3 | `--clients` | `30000`（`--help` 示例显示 `10000`） | 并发建立的 MQTT 客户端总数 |
| 4 | `--connectRate` | `2000` | 每秒最大 `CONNECT` 建连速率 |
| 5 | `--connectTimeoutMs` | `5000` | TCP 建连超时时间（毫秒） |
| 6 | `--ioThreads` | `max(CPUs, 4)`（`--help` 示例显示 `8`） | 压测端 Netty I/O 事件循环线程数 |
| 7 | `--clientPrefix` | `bench-client` | 客户端 ID 前缀（生成 `<prefix>-<index>`） |
| 8 | `--keepAliveSeconds` | `120` | MQTT `KeepAlive` 心跳间隔（秒） |
| 9 | `--cleanSession` | `true` | `CONNECT` 时是否携带 `cleanSession=true` |
| 10 | `--subscribe` | `false` | `CONNACK` 成功后是否自动订阅 |
| 11 | `--subscribeMode` | `wildcard` | 订阅模式：`wildcard`（`<topicPrefix>/#`）或 `exact`（按分片 1:1 精确订阅） |
| 12 | `--topicPrefix` | `bench/topic` | 发布/订阅主题前缀 |
| 13 | `--topicShards` | `1024` | 发布时轮询的主题分片数量 |
| 14 | `--publishRate` | `0` | 目标每秒发布消息数（`0` 表示仅建连压测） |
| 15 | `--payloadBytes` | `128` | 单条消息载荷字节数（启用 `--measureLatency` 需 `>= 16`） |
| 16 | `--qos` | `0` | 发布 QoS 等级（支持 `0` / `1`，其他值回退为 `0`） |
| 17 | `--reportSeconds` | `5` | 周期性状态输出间隔（秒） |
| 18 | `--durationSeconds` | `0` | 自动退出的持续时长（秒；`0` 为持续运行，`> 0` 结束后打印 `[SUMMARY]`） |
| 19 | `--measureLatency` | `false` | 嵌入 16 字节魔数 + `System.nanoTime()` 头以统计 P50/P95/P99/Max 延迟 |

### 多场景压测命令

```bash
# 场景 1：1 万空闲连接爬坡
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=10000 --connectRate=2000 --subscribe=false --publishRate=0 --durationSeconds=15"

# 场景 2：QoS 0 点对点（1:1 精确订阅）+ 延迟采样
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=500 --connectRate=2000 --subscribe=true --subscribeMode=exact --topicShards=500 --publishRate=50000 --payloadBytes=128 --qos=0 --measureLatency=true --durationSeconds=20"

# 场景 3：QoS 1 持久化吞吐（balanced 模式，1:1 精确订阅）
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=500 --connectRate=2000 --subscribe=true --subscribeMode=exact --topicShards=500 --publishRate=15000 --payloadBytes=128 --qos=1 --measureLatency=true --durationSeconds=20"

# 场景 4：QoS 0 1:20 扇出（通配符订阅）
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=20 --connectRate=2000 --subscribe=true --subscribeMode=wildcard --topicShards=20 --publishRate=2500 --payloadBytes=128 --qos=0 --measureLatency=true --durationSeconds=20"

# JMH 热路径微基准（Fork JVM，与 CI bench.yml 一致）
./mvnw -B -pl jmqx-bench -am -DskipTests install
./mvnw -B -pl jmqx-bench dependency:build-classpath -Dmdep.outputFile=target/bench.cp
java -cp "jmqx-bench/target/classes:$(cat jmqx-bench/target/bench.cp)" \
  org.openjdk.jmh.Main BrokerHotPathBenchmark -f 1 -wi 2 -i 3
```

:::warning 排查单机回环测试中的长尾延迟
当 Broker 与压测端共享同一台机器 CPU 时，GC 或操作系统调度抖动会放大 `Max` 延迟（例如场景 2 中的 `366.49 ms`）。对生产集群进行性能验收时，务必将压测端部署在同一低延迟内网的**独立机器**上。
:::

## 下一步

- 前往 [完整配置参考](./configuration-reference.md) 调整持久化模式与异步队列参数。
- 查阅 [客户端最佳实践](./client-best-practices.md) 优化客户端重连与 QoS 选型。
- 通过 [可观测性与追踪](../deployment-and-ops/observability-and-tracing.md) 持续监控吞吐饱和度与 GC 停顿。
