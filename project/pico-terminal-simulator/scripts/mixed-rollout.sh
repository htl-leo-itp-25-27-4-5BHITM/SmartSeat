#!/usr/bin/env sh
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
MODULE_ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)
JAR="$MODULE_ROOT/target/pico-terminal-simulator.jar"
: "${SMARTSEAT_SIM_BROKER_HOST:?Set SMARTSEAT_SIM_BROKER_HOST before running}"
test -f "$JAR" || { echo 'Package the simulator first with ./mvnw package.' >&2; exit 2; }
cleanup() { kill "${ENVELOPE_PID:-}" "${LEGACY_PID:-}" 2>/dev/null || true; }
trap cleanup EXIT INT TERM
java -jar "$JAR" --seat-id 901 --mode envelope --scenario continuous-motion & ENVELOPE_PID=$!
java -jar "$JAR" --seat-id 902 --mode legacy --scenario continuous-motion & LEGACY_PID=$!
wait "$ENVELOPE_PID"
wait "$LEGACY_PID"
trap - EXIT INT TERM
