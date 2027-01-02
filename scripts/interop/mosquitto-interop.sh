#!/usr/bin/env bash
set -euo pipefail

HOST="${JMQX_HOST:-127.0.0.1}"
PORT="${JMQX_MQTT_PORT:-1883}"
RUN_ID="mosq-$(date +%s)-$$"
TMP_DIR="$(mktemp -d)"
PIDS=()

cleanup() {
  for pid in "${PIDS[@]:-}"; do
    if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then
      kill "$pid" 2>/dev/null || true
      wait "$pid" 2>/dev/null || true
    fi
  done
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

command -v mosquitto_pub >/dev/null 2>&1 || { echo "ERROR: mosquitto_pub not found in PATH" >&2; exit 1; }
command -v mosquitto_sub >/dev/null 2>&1 || { echo "ERROR: mosquitto_sub not found in PATH" >&2; exit 1; }

wait_for_file_content() {
  local file="$1"
  local expected="$2"
  local timeout_sec="${3:-10}"
  local deadline=$((SECONDS + timeout_sec))
  while [ "$SECONDS" -lt "$deadline" ]; do
    if [ -f "$file" ] && grep -Fq "$expected" "$file"; then
      return 0
    fi
    sleep 0.1
  done
  echo "ERROR: timed out waiting for '$expected' in $file; got:" >&2
  cat "$file" >&2 || true
  return 1
}

echo "Mosquitto CLI interop suite -> ${HOST}:${PORT} (runId=${RUN_ID})"

# 1. MQTT 3.1.1 QoS 1 round-trip
OUT1="${TMP_DIR}/v311.out"
mosquitto_sub -h "$HOST" -p "$PORT" -V 311 -q 1 -C 1 -t "interop/${RUN_ID}/v311" >"$OUT1" &
PID1=$!
PIDS+=("$PID1")
sleep 0.3
mosquitto_pub -h "$HOST" -p "$PORT" -V 311 -q 1 -t "interop/${RUN_ID}/v311" -m "v311-hello"
wait "$PID1"
grep -Fxq "v311-hello" "$OUT1"
echo "[PASS] MQTT 3.1.1 QoS 1 round-trip"

# 2. MQTT 5.0 QoS 0/1/2 round-trip
for qos in 0 1 2; do
  OUT_Q="${TMP_DIR}/v5-q${qos}.out"
  mosquitto_sub -h "$HOST" -p "$PORT" -V mqttv5 -q "$qos" -C 1 -t "interop/${RUN_ID}/v5/q${qos}" >"$OUT_Q" &
  PID_Q=$!
  PIDS+=("$PID_Q")
  sleep 0.3
  mosquitto_pub -h "$HOST" -p "$PORT" -V mqttv5 -q "$qos" -t "interop/${RUN_ID}/v5/q${qos}" -m "v5-q${qos}-ok"
  wait "$PID_Q"
  grep -Fxq "v5-q${qos}-ok" "$OUT_Q"
done
echo "[PASS] MQTT 5.0 QoS 0/1/2 round-trip"

# 3. MQTT 5.0 User Properties
OUT3="${TMP_DIR}/v5-props.out"
mosquitto_sub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 -C 1 -F '%t|%p|%P' -t "interop/${RUN_ID}/props" >"$OUT3" &
PID3=$!
PIDS+=("$PID3")
sleep 0.3
mosquitto_pub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 \
  -D publish user-property trace-id mosq-v5-ok \
  -t "interop/${RUN_ID}/props" -m "props-body"
wait "$PID3"
wait_for_file_content "$OUT3" "interop/${RUN_ID}/props|props-body|"
wait_for_file_content "$OUT3" "trace-id"
wait_for_file_content "$OUT3" "mosq-v5-ok"
echo "[PASS] MQTT 5.0 user properties"

# 4. Retained replay & zero-length clear
RET_TOPIC="interop/${RUN_ID}/retained"
OUT4A="${TMP_DIR}/ret-replay.out"
mosquitto_pub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 -r -t "$RET_TOPIC" -m "sticky-mosq"
sleep 0.2
mosquitto_sub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 -C 1 -W 5 -t "$RET_TOPIC" >"$OUT4A"
grep -Fxq "sticky-mosq" "$OUT4A"

mosquitto_pub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 -r -n -t "$RET_TOPIC"
sleep 0.2
OUT4B="${TMP_DIR}/ret-cleared.out"
mosquitto_sub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 -C 1 -W 2 -t "$RET_TOPIC" >"$OUT4B" || true
if [ -s "$OUT4B" ]; then
  echo "ERROR: retained message was not cleared; got: $(cat "$OUT4B")" >&2
  exit 1
fi
echo "[PASS] Retained message replay & clear"

# 5. Shared subscription ($share)
OUT5="${TMP_DIR}/share.out"
SHARE_FILTER="\$share/mosq-workers-${RUN_ID}/interop/${RUN_ID}/jobs"
mosquitto_sub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 -C 4 -W 10 -t "$SHARE_FILTER" >"$OUT5" &
PID5=$!
PIDS+=("$PID5")
sleep 0.3
for i in 1 2 3 4; do
  mosquitto_pub -h "$HOST" -p "$PORT" -V mqttv5 -q 1 -t "interop/${RUN_ID}/jobs" -m "job-${i}"
done
wait "$PID5"
COUNT5="$(wc -l < "$OUT5" | tr -d ' ')"
if [ "$COUNT5" -ne 4 ]; then
  echo "ERROR: expected 4 shared deliveries, got ${COUNT5}" >&2
  cat "$OUT5" >&2
  exit 1
fi
echo "[PASS] MQTT 5.0 shared subscription (\$share)"

# 6. $SYS publish protection & wildcard isolation
SYS_TOPIC="\$SYS/mosq/${RUN_ID}/probe"
NORMAL_TOPIC="interop/${RUN_ID}/normal"
OUT6_WILD="${TMP_DIR}/sys-wild.out"
OUT6_SYS="${TMP_DIR}/sys-explicit.out"
mosquitto_sub -h "$HOST" -p "$PORT" -V mqttv5 -q 0 -W 2 -F '%t|%p' -t "#" >"$OUT6_WILD" &
PID6_WILD=$!
PIDS+=("$PID6_WILD")
mosquitto_sub -h "$HOST" -p "$PORT" -V mqttv5 -q 0 -W 2 -F '%t|%p' -t "\$SYS/mosq/${RUN_ID}/#" >"$OUT6_SYS" &
PID6_SYS=$!
PIDS+=("$PID6_SYS")
sleep 0.4
mosquitto_pub -h "$HOST" -p "$PORT" -V mqttv5 -q 0 -t "$SYS_TOPIC" -m "spoofed-${RUN_ID}"
mosquitto_pub -h "$HOST" -p "$PORT" -V mqttv5 -q 0 -t "$NORMAL_TOPIC" -m "normal-${RUN_ID}"
wait "$PID6_SYS" || true
wait "$PID6_WILD" || true
grep -Fq "${NORMAL_TOPIC}|normal-${RUN_ID}" "$OUT6_WILD"
if [ -s "$OUT6_SYS" ]; then
  echo "ERROR: external client unexpectedly published to \$SYS: $(cat "$OUT6_SYS")" >&2
  exit 1
fi
if grep -Fq '$SYS/' "$OUT6_WILD"; then
  echo "ERROR: wildcard '#' unexpectedly received \$SYS message: $(cat "$OUT6_WILD")" >&2
  exit 1
fi
echo "[PASS] \$SYS publish protection & wildcard isolation"

echo "All 6 Mosquitto CLI interoperability checks passed."
