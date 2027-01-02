# JMQX Benchmarks (`jmqx-bench`)

This module contains two benchmarking tools:

1. **MQTT Load Generator** (`com.jmqx.bench.JmqxBenchApplication`) for end-to-end connection, throughput, and latency (`P50` / `P95` / `P99` / `Max`) testing against a running broker.
2. **JMH Microbenchmarks** (`com.jmqx.bench.BrokerHotPathBenchmark`) for measuring core hot paths (`TopicMatcher`, `LocalSubscriptionRegistry`, and `CompiledRuleSql`).

See **[docs/BENCHMARKS.md](../docs/BENCHMARKS.md)** for measured results, hardware specs, and client interoperability matrix.

## One-Command Reproducible Suite

Run the full isolated end-to-end suite (10k connections, QoS 0 point-to-point, QoS 1 persistent `balanced` RocksDB, QoS 0 1:20 fan-out, and forked JMH microbenchmarks):

```bash
./scripts/bench/run-reproducible-bench.sh
```

If `jmqx-app.jar` and `jmqx-bench/target/bench.cp` are already built, pass `SKIP_BUILD=1`.

## Run JMH Microbenchmarks Only

Compile the module and install reactor dependencies locally:

```bash
./mvnw -B -pl jmqx-bench -am -DskipTests install
```

Run the full forked benchmark suite:

```bash
./mvnw -B -pl jmqx-bench dependency:build-classpath -Dmdep.outputFile=target/bench.cp
java -cp "jmqx-bench/target/classes:$(cat jmqx-bench/target/bench.cp)" \
  org.openjdk.jmh.Main BrokerHotPathBenchmark
```

Run a quick smoke benchmark (single iteration, in-process):

```bash
./mvnw -B -pl jmqx-bench exec:java \
  -Dexec.mainClass=org.openjdk.jmh.Main \
  -Dexec.args="BrokerHotPathBenchmark -f 0 -wi 1 -i 1 -r 100ms -w 100ms"
```

## Run MQTT Load Generator Directly

```bash
./mvnw -B -pl jmqx-bench exec:java -Dexec.args="\
  --host=127.0.0.1 --port=1883 --clients=500 --connectRate=5000 \
  --subscribe=true --subscribeMode=exact --topicShards=500 \
  --publishRate=50000 --payloadBytes=128 --qos=0 \
  --measureLatency=true --durationSeconds=20"
```

Key flags added in the reproducible suite:

- `--durationSeconds=0` — run until interrupted when `0`, or auto-exit after `N` seconds with a `[SUMMARY]` line.
- `--measureLatency=false` — embed a 16-byte magic + `System.nanoTime()` header (when `payloadBytes >= 16`) to report end-to-end `p50Ms`, `p95Ms`, `p99Ms`, and `maxMs`.
- `--subscribeMode=wildcard` — `wildcard` subscribes to `topicPrefix/#`; `exact` subscribes client `i` to `topicPrefix/(i % topicShards)` for 1:1 throughput/latency measurement.
