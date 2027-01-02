# JMQX Benchmarks (`jmqx-bench`)

This module contains two benchmarking tools:

1. **MQTT Load Generator** (`com.jmqx.bench.JmqxBenchApplication`) for end-to-end connection and throughput testing against a running broker.
2. **JMH Microbenchmarks** (`com.jmqx.bench.BrokerHotPathBenchmark`) for measuring core hot paths (`TopicMatcher`, `LocalSubscriptionRegistry`, and `CompiledRuleSql`).

## Run JMH Microbenchmarks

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

## Run MQTT Load Generator

```bash
./mvnw -B -pl jmqx-bench exec:java
```
