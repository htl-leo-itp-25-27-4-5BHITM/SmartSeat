#!/usr/bin/env sh
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
MODULE_ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)
COMPOSE="$MODULE_ROOT/broker/docker-compose.yml"
JAR="$MODULE_ROOT/target/pico-terminal-simulator.jar"
EVIDENCE="$MODULE_ROOT/target/outage-evidence.ndjson"
test ! -e "$EVIDENCE" || { echo "Evidence already exists: $EVIDENCE" >&2; exit 2; }
cleanup() {
  kill "${SIM_PID:-}" 2>/dev/null || true
  docker compose -f "$COMPOSE" down --volumes
}
trap cleanup EXIT INT TERM
docker compose -f "$COMPOSE" up -d --wait
java -jar "$JAR" --broker-host 127.0.0.1 --broker-port 18883 --seat-id 903 --debug --evidence "$EVIDENCE" & SIM_PID=$!
sleep 3
docker compose -f "$COMPOSE" stop mosquitto
sleep 3
docker compose -f "$COMPOSE" start mosquitto
sleep 5
kill "$SIM_PID" 2>/dev/null || true
wait "$SIM_PID" 2>/dev/null || true
grep -q '"event":"connection_lost"' "$EVIDENCE"
grep -q '"event":"connected"' "$EVIDENCE"
echo "Verified broker outage/recovery evidence at $EVIDENCE"
