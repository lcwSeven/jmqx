---
sidebar_position: 1
title: "性能调优、容量规划与压测指南"
description: "涵盖 JVM 与 Linux 内核调优、主题与安全策略最佳实践、单节点容量参考规格，以及内置压测工具 jmqx-bench 的全部 19 个 CLI 参数说明。"
---

涵盖 JVM 与 Linux 内核调优、主题与安全策略最佳实践、单节点容量参考规格，以及内置压测工具 jmqx-bench 的全部 19 个 CLI 参数说明。

## 单节点容量规划参考（JDK 25 + ZGC + Compact Headers） {#bp-sizing}

| 目标规模（长连接） | 推荐角色与耐久性 | CPU / 内存 | 关键 JVM / OS 参数 |
| --- | --- | --- | --- |
| 100k 连接 | Core 或 Replicant（`balanced`） | 4C / 8GB | `-Xms4g -Xmx4g -XX:+UseZGC` |
| 300k 连接 | Replicant（`memory_first`） | 8C / 16GB | `-Xms8g -Xmx8g -XX:+UseZGC -XX:+UseCompactObjectHeaders` |
| 1M+ 连接 | 3 Core + N Replicant 集群 | 每节点 8~16C / 16~32GB | 开启 `io_uring` / `epoll` + `nofile=2097152` |

## Linux 内核参数与文件句柄 {#bp-linux}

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

```ini title="/etc/security/limits.d/jmqx.conf"
* soft nofile 2097152
* hard nofile 2097152
```

## 生产最佳实践清单 {#bp-guidelines}

- **主题设计**：尽量使用精确主题以获得最快的订阅匹配效率，避免根级 `#` 订阅与过深层级通配符；高频周期上报开启 MQTT 5.0 `Topic Alias`，减少报文头开销。
- **Auth / ACL 防雪崩**：认证与授权链按“高命中低延迟 → 低命中外部源”排序；合理配置内存认证/ACL 缓存 TTL 与容量，外部 HTTP 鉴权务必设置超时与限流。
- **规则引擎隔离**：慢速外部目标（Webhook/JDBC）不要与关键 Republish 动作共用同一条规则；持续监控 `dropped` / `deadLetter` 指标并及时扩容下游。
- **Retained 治理**：生产环境务必限制 `maxEntries`、`maxBytes` 与 `maxPayloadBytes`，并保留默认的 `evict_lru` 淘汰策略防止内存膨胀。
- **集群状态分区调优**：默认 `routeShards=4` / `sessionShards=4`，高写入集群可按 Core CPU 核数升至 `8`；Core 节点建议挂载独立低延迟 SSD 以保障本地持久化存储性能。

## `jmqx-bench` 完整 CLI 参数表 {#bp-bench}

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `--host` | `127.0.0.1` | 目标 Broker 主机地址 |
| `--port` | `1883` | 目标 Broker 端口 |
| `--clients` | `10000` | 并发客户端总数 |
| `--connectRate` | `2000` | 每秒发起 CONNECT 速率上限 |
| `--connectTimeoutMs` | `5000` | TCP 连接超时（毫秒） |
| `--ioThreads` | `8` | 压测端并发 I/O 线程数 |
| `--clientPrefix` | `bench-client` | 客户端 ID 前缀 |
| `--keepAliveSeconds` | `120` | MQTT KeepAlive 秒数 |
| `--cleanSession` | `true` | 是否使用 Clean Session |
| `--subscribe` | `false` | 连接后是否自动订阅 `topicPrefix/#` |
| `--topicPrefix` | `bench/topic` | 压测主题前缀 |
| `--topicShards` | `1024` | 发布主题分片数 |
| `--publishRate` | `0` | 每秒发布消息数（`0` 表示仅测长连接） |
| `--payloadBytes` | `128` | 单条消息载荷字节数 |
| `--qos` | `0` | 发布 QoS（支持 `0` / `1`） |
| `--reportSeconds` | `5` | 统计日志打印周期（秒） |
| `--durationSeconds` | `0` | 运行时长（秒）；`0` 为持续运行，`> 0` 到期自动输出 `[SUMMARY]` 并退出 |
| `--measureLatency` | `false` | 开启端到端延迟采样（`payloadBytes >= 16` 时写入纳秒时间戳，统计 P50/P95/P99/Max） |
| `--subscribeMode` | `wildcard` | 订阅模式：`wildcard`（`topicPrefix/#`）或 `exact`（按分片 1:1 精确订阅） |

### 常用压测场景命令

```bash
# 场景 1：10k 纯长连接爬坡
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=10000 --connectRate=2000 --subscribe=false --publishRate=0"

# 场景 2：QoS 0 高吞吐发布与扇出
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=50000 --payloadBytes=128 --qos=0"

# 场景 3：QoS 1 持久化吞吐
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=20000 --payloadBytes=256 --qos=1"

# 场景 4：JMH 关键路径微基准（独立 Fork JVM，与 CI bench.yml 一致）
./mvnw -B -pl jmqx-bench -am -DskipTests install
./mvnw -B -pl jmqx-bench dependency:build-classpath -Dmdep.outputFile=target/bench.cp
java -cp "jmqx-bench/target/classes:$(cat jmqx-bench/target/bench.cp)" \
  org.openjdk.jmh.Main BrokerHotPathBenchmark

# 可选：单进程快速冒烟测试
./mvnw -B -pl jmqx-bench exec:java \
  -Dexec.mainClass=org.openjdk.jmh.Main \
  -Dexec.args="BrokerHotPathBenchmark -f 0 -wi 1 -i 1 -r 100ms -w 100ms"
```

完整可复现压测报告与第三方客户端互通矩阵见 [docs/BENCHMARKS.md ↗](https://github.com/lcwSeven/jmqx/blob/master/docs/BENCHMARKS.md)（一键复现脚本：[scripts/bench/run-reproducible-bench.sh ↗](https://github.com/lcwSeven/jmqx/blob/master/scripts/bench/run-reproducible-bench.sh)）。CI 已通过 [.github/workflows/bench.yml ↗](https://github.com/lcwSeven/jmqx/blob/master/.github/workflows/bench.yml) 定时与手动执行 JMH 性能回归门禁。
