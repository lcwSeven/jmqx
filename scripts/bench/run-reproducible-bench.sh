#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT_DIR"

MQTT_PORT="${JMQX_BENCH_MQTT_PORT:-11883}"
WS_PORT="${JMQX_BENCH_WS_PORT:-18083}"
ADMIN_PORT="${JMQX_BENCH_ADMIN_PORT:-18181}"
CORE_PORT="${JMQX_BENCH_CORE_PORT:-17810}"
MSG_PORT="${JMQX_BENCH_MSG_PORT:-17910}"
RAFT_PORT="${JMQX_BENCH_RAFT_PORT:-27810}"
SKIP_BUILD="${SKIP_BUILD:-0}"

WORK_DIR="$(mktemp -d)"
BROKER_LOG="${WORK_DIR}/broker.log"
BROKER_PID=""

cleanup() {
  if [ -n "$BROKER_PID" ] && kill -0 "$BROKER_PID" 2>/dev/null; then
    kill -TERM "$BROKER_PID" 2>/dev/null || true
    for _ in $(seq 1 30); do
      kill -0 "$BROKER_PID" 2>/dev/null || break
      sleep 0.2
    done
    if kill -0 "$BROKER_PID" 2>/dev/null; then
      kill -9 "$BROKER_PID" 2>/dev/null || true
    fi
  fi
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT

echo "=== JMQX Reproducible Benchmark Suite ==="
echo "Date:     $(date -u '+%Y-%m-%dT%H:%M:%SZ')"
echo "Git SHA:  $(git rev-parse --short HEAD 2>/dev/null || echo 'unknown')"
echo "OS:       $(uname -srm)"
if command -v sysctl >/dev/null 2>&1; then
  echo "CPU:      $(sysctl -n machdep.cpu.brand_string 2>/dev/null || nproc 2>/dev/null || echo 'unknown') ($(sysctl -n hw.ncpu 2>/dev/null || nproc 2>/dev/null || echo '?') cores)"
  echo "Memory:   $(( $(sysctl -n hw.memsize 2>/dev/null || echo 0) / 1024 / 1024 / 1024 )) GiB"
elif command -v lscpu >/dev/null 2>&1; then
  echo "CPU:      $(lscpu | awk -F: '/Model name/ {gsub(/^ +/, "", $2); print $2; exit}') ($(nproc) cores)"
  echo "Memory:   $(free -h | awk '/Mem:/ {print $2}')"
fi
echo "JDK:      $(java -version 2>&1 | head -n 1)"
echo "JVM Args: -Xms1g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders"
echo "Ports:    mqtt=${MQTT_PORT}, ws=${WS_PORT}, admin=${ADMIN_PORT}"
echo ""

if [ "$SKIP_BUILD" != "1" ]; then
  echo "[1/3] Building jmqx-app.jar and jmqx-bench classpath..."
  ./mvnw -B -pl jmqx-app,jmqx-bench -am -DskipTests install >/dev/null
  ./mvnw -B -pl jmqx-bench dependency:build-classpath -Dmdep.outputFile=target/bench.cp >/dev/null
fi

BENCH_CP="jmqx-bench/target/classes:$(cat jmqx-bench/target/bench.cp)"
APP_JAR="jmqx-app/target/jmqx-app.jar"

print_rss_mb() {
  if [ -n "$BROKER_PID" ] && kill -0 "$BROKER_PID" 2>/dev/null; then
    local rss_kb
    rss_kb="$(ps -o rss= -p "$BROKER_PID" | tr -d ' ')"
    awk -v kb="$rss_kb" 'BEGIN { printf "%.1f MiB (%d KiB)", kb/1024.0, kb }'
  else
    echo "n/a"
  fi
}

echo "[2/3] Starting isolated JMQX broker (durability=balanced)..."
java -Xms1g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=bench-node \
  -Djmqx.broker.host=127.0.0.1 \
  -Djmqx.broker.port="$MQTT_PORT" \
  -Djmqx.broker.mqtts.enabled=false \
  -Djmqx.broker.websocket.enabled=true \
  -Djmqx.broker.websocket.host=127.0.0.1 \
  -Djmqx.broker.websocket.port="$WS_PORT" \
  -Djmqx.broker.wss.enabled=false \
  -Djmqx.admin.enabled=false \
  -Djmqx.admin.panel.enabled=true \
  -Djmqx.admin.panel.host=127.0.0.1 \
  -Djmqx.admin.panel.port="$ADMIN_PORT" \
  -Djmqx.storage.rocksdb.path="${WORK_DIR}/rocksdb" \
  -Djmqx.storage.durability=balanced \
  -Djmqx.cluster.role=core \
  -Djmqx.cluster.core.bindHost=127.0.0.1 \
  -Djmqx.cluster.core.port="$CORE_PORT" \
  -Djmqx.cluster.coreEndpoints="127.0.0.1:${CORE_PORT}" \
  -Djmqx.cluster.message.bindHost=127.0.0.1 \
  -Djmqx.cluster.message.port="$MSG_PORT" \
  -Djmqx.cluster.message.advertiseEndpoint="127.0.0.1:${MSG_PORT}" \
  -Djmqx.cluster.raft.serverId="127.0.0.1:${RAFT_PORT}" \
  -Djmqx.cluster.raft.initialConf="127.0.0.1:${RAFT_PORT}" \
  -Djmqx.cluster.raft.dataPath="${WORK_DIR}/raft" \
  -Djmqx.cluster.nodeEndpoints="bench-node=127.0.0.1:${MSG_PORT}" \
  -jar "$APP_JAR" >"$BROKER_LOG" 2>&1 &
BROKER_PID=$!

for _ in $(seq 1 90); do
  if curl -fsS "http://127.0.0.1:${ADMIN_PORT}/healthz" >/dev/null 2>&1; then
    break
  fi
  if ! kill -0 "$BROKER_PID" 2>/dev/null; then
    echo "ERROR: Broker exited early. Log tail:" >&2
    tail -n 60 "$BROKER_LOG" >&2
    exit 1
  fi
  sleep 0.5
done
curl -fsS "http://127.0.0.1:${ADMIN_PORT}/healthz" >/dev/null
echo "Broker ready (pid=${BROKER_PID}), baseline RSS: $(print_rss_mb)"
echo ""

run_scenario() {
  local label="$1"
  shift
  echo "--- Scenario: ${label} ---"
  java -Xms512m -Xmx1g -XX:+UseZGC \
    -cp "$BENCH_CP" \
    com.jmqx.bench.JmqxBenchApplication \
    --host=127.0.0.1 --port="$MQTT_PORT" --reportSeconds=5 "$@" 2>&1 | grep -E '\[SUMMARY\]|JMQX-BENCH start' || true
  echo "Broker RSS after scenario: $(print_rss_mb)"
  echo ""
  sleep 2
}

run_scenario "1. 10k Idle Connections Ramp-Up" \
  --clients=10000 --connectRate=5000 --subscribe=false --publishRate=0 \
  --clientPrefix=bench-idle --durationSeconds=15

run_scenario "2. QoS 0 Point-to-Point (500 clients, 1:1 exact, 128B)" \
  --clients=500 --connectRate=5000 --subscribe=true --subscribeMode=exact \
  --topicPrefix=bench/q0 --topicShards=500 --publishRate=50000 \
  --payloadBytes=128 --qos=0 --measureLatency=true --clientPrefix=bench-q0 --durationSeconds=20

run_scenario "3. QoS 1 Persistent balanced RocksDB (500 clients, 1:1 exact, 128B)" \
  --clients=500 --connectRate=5000 --subscribe=true --subscribeMode=exact \
  --topicPrefix=bench/q1 --topicShards=500 --publishRate=15000 \
  --payloadBytes=128 --qos=1 --measureLatency=true --clientPrefix=bench-q1 --durationSeconds=20

run_scenario "4. QoS 0 Fan-Out 1:20 (20 wildcard subscribers, 128B)" \
  --clients=20 --connectRate=1000 --subscribe=true --subscribeMode=wildcard \
  --topicPrefix=bench/fanout --topicShards=64 --publishRate=2500 \
  --payloadBytes=128 --qos=0 --measureLatency=true --clientPrefix=bench-fo --durationSeconds=20

echo "Stopping broker before JMH microbenchmarks..."
kill -TERM "$BROKER_PID" 2>/dev/null || true
wait "$BROKER_PID" 2>/dev/null || true
BROKER_PID=""
echo ""

echo "[3/3] Running forked JMH BrokerHotPathBenchmark (-f 1 -wi 2 -i 3)..."
java -cp "$BENCH_CP" org.openjdk.jmh.Main BrokerHotPathBenchmark -f 1 -wi 2 -i 3
echo ""
echo "=== Benchmark Suite Complete ==="
