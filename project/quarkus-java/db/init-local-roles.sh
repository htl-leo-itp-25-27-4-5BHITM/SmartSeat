#!/usr/bin/env bash
set -euo pipefail

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" -v ON_ERROR_STOP=1 <<'SQL'
\getenv migration_password SMARTSEAT_MIGRATION_PASSWORD
\getenv runtime_password SMARTSEAT_DB_PASSWORD
CREATE ROLE smartseat_migration LOGIN PASSWORD :'migration_password';
CREATE ROLE smartseat_runtime LOGIN PASSWORD :'runtime_password';
SQL

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" -v ON_ERROR_STOP=1 \
  -v migration_role=smartseat_migration -v runtime_role=smartseat_runtime -f /tmp/smartseat-roles.sql
