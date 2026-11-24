#!/usr/bin/env sh
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
MODULE_ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)
COMPOSE="$MODULE_ROOT/broker/docker-compose.yml"
cleanup() { docker compose -f "$COMPOSE" down --volumes; }
trap cleanup EXIT INT TERM
docker compose -f "$COMPOSE" up -d --wait
SMARTSEAT_SIM_IT_HOST=127.0.0.1 SMARTSEAT_SIM_IT_PORT=18883 \
  "$MODULE_ROOT/mvnw" -B verify -Pbroker-it
