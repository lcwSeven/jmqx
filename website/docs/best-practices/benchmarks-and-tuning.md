---
sidebar_position: 1
title: "Performance Tuning, Capacity Planning & Benchmark Guide"
description: "Covers JVM and Linux kernel tuning, topic and security best practices, single-node capacity sizing, and all 19 CLI flags of the built-in benchmark tool jmqx-bench."
---

Covers JVM and Linux kernel tuning, topic and security best practices, single-node capacity sizing, and all 19 CLI flags of the built-in benchmark tool jmqx-bench.

## Single-Node Capacity Reference (JDK 25 + ZGC + Compact Headers) {#bp-sizing}

| Target Scale (Connections) | Recommended Role & Durability | CPU / Memory | Key JVM / OS Settings |
| --- | --- | --- | --- |
| 100k connections | Core or Replicant (`balanced`) | 4C / 8GB | `-Xms4g -Xmx4g -XX:+UseZGC` |
| 300k connections | Replicant (`memory_first`) | 8C / 16GB | `-Xms8g -Xmx8g -XX:+UseZGC -XX:+UseCompactObjectHeaders` |
| 1M+ connections | 3 Core + N Replicant cluster | 8-16C / 16-32GB per node | Enable `io_uring` / `epoll` + `nofile=2097152` |

## Linux Kernel Parameters & File Descriptors {#bp-linux}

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

## Production Best Practices Checklist {#bp-guidelines}

- **Topic Design**: Prefer exact topics for fast subscription matching, and avoid root-level `#` subscriptions or deeply nested wildcards; enable MQTT 5.0 `Topic Alias` for high-frequency telemetry to reduce packet header overhead.
- **Auth / ACL Protection**: Order auth and ACL chains from fast, high-hit local sources to slower external sources; tune in-memory auth/ACL cache TTL and capacity carefully, and always set timeouts and rate limits on external HTTP providers.
- **Rule Engine Isolation**: Do not combine slow external targets (Webhook/JDBC) with critical Republish actions in the same rule; monitor `dropped` / `deadLetter` metrics and scale downstream consumers promptly.
- **Retained Governance**: Always cap `maxEntries`, `maxBytes`, and `maxPayloadBytes` in production, and keep the default `evict_lru` overflow strategy to bound memory usage.
- **Cluster State Partitioning**: Default `routeShards=4` / `sessionShards=4` can be raised to `8` based on Core CPU cores for write-heavy clusters; mount dedicated low-latency SSDs on Core nodes for persistent local storage.

## `jmqx-bench` Complete CLI Reference {#bp-bench}

| Flag | Default | Description |
| --- | --- | --- |
| `--host` | `127.0.0.1` | Target broker hostname or IP |
| `--port` | `1883` | Target broker port |
| `--clients` | `10000` | Total concurrent clients |
| `--connectRate` | `2000` | Maximum CONNECT attempts per second |
| `--connectTimeoutMs` | `5000` | TCP connect timeout (milliseconds) |
| `--ioThreads` | `8` | Concurrent I/O threads on the benchmark client |
| `--clientPrefix` | `bench-client` | Client ID prefix |
| `--keepAliveSeconds` | `120` | MQTT KeepAlive interval in seconds |
| `--cleanSession` | `true` | Whether to use Clean Session |
| `--subscribe` | `false` | Automatically subscribe to `topicPrefix/#` after connecting |
| `--topicPrefix` | `bench/topic` | Benchmark topic prefix |
| `--topicShards` | `1024` | Number of publish topic shards |
| `--publishRate` | `0` | Messages published per second (`0` for connection-only test) |
| `--payloadBytes` | `128` | Payload size per message in bytes |
| `--qos` | `0` | Publish QoS level (supports `0` / `1`) |
| `--reportSeconds` | `5` | Statistics reporting interval (seconds) |
| `--durationSeconds` | `0` | Auto-exit duration in seconds (`0` runs indefinitely; `> 0` prints `[SUMMARY]` and exits) |
| `--measureLatency` | `false` | Embed nanosecond timestamp header (`payloadBytes >= 16`) to report P50/P95/P99/Max latency |
| `--subscribeMode` | `wildcard` | Subscription mode: `wildcard` (`topicPrefix/#`) or `exact` (1:1 per shard) |

### Common Benchmark Scenarios

```bash
# Scenario 1: 10k idle connection ramp-up
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=10000 --connectRate=2000 --subscribe=false --publishRate=0"

# Scenario 2: QoS 0 high-throughput publish & fan-out
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=50000 --payloadBytes=128 --qos=0"

# Scenario 3: QoS 1 persistent throughput
./mvnw -pl jmqx-bench -am exec:java \
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=20000 --payloadBytes=256 --qos=1"

# Scenario 4: JMH hot-path microbenchmarks (forked JVM, matching CI bench.yml)
./mvnw -B -pl jmqx-bench -am -DskipTests install
./mvnw -B -pl jmqx-bench dependency:build-classpath -Dmdep.outputFile=target/bench.cp
java -cp "jmqx-bench/target/classes:$(cat jmqx-bench/target/bench.cp)" \
  org.openjdk.jmh.Main BrokerHotPathBenchmark

# Optional quick in-process smoke run
./mvnw -B -pl jmqx-bench exec:java \
  -Dexec.mainClass=org.openjdk.jmh.Main \
  -Dexec.args="BrokerHotPathBenchmark -f 0 -wi 1 -i 1 -r 100ms -w 100ms"
```

See [docs/BENCHMARKS.md ↗](https://github.com/lcwSeven/jmqx/blob/master/docs/BENCHMARKS.md) for the full reproducible benchmark report and client interoperability matrix (one-command runner: [scripts/bench/run-reproducible-bench.sh ↗](https://github.com/lcwSeven/jmqx/blob/master/scripts/bench/run-reproducible-bench.sh)). Automated JMH regression thresholds run on schedule and manual dispatch via [.github/workflows/bench.yml ↗](https://github.com/lcwSeven/jmqx/blob/master/.github/workflows/bench.yml).
