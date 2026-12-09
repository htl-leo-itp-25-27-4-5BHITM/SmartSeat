#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
export MSYS_NO_PATHCONV=1
container="smartseat-db-verify-$$"
fixture_password="$(openssl rand -hex 18)"
trap 'docker rm -f "$container" >/dev/null' EXIT
docker run --rm -d --name "$container" -p 127.0.0.1::5432 \
  -e "POSTGRES_PASSWORD=$fixture_password" postgres:16 >/dev/null
for (( attempt = 0; attempt < 60; attempt++ )); do
  if docker exec "$container" pg_isready -h 127.0.0.1 -U postgres >/dev/null; then break; fi
  sleep 1
done
docker exec "$container" pg_isready -h 127.0.0.1 -U postgres
address="$(docker port "$container" 5432/tcp | tr -d '\r')"

psql() {
  docker exec -i "$container" psql -X -A -t -v ON_ERROR_STOP=1 "$@" | tr -d '\r'
}

reject() {
  if "$@" >/dev/null 2>&1; then
    echo "Expected rejection: $*" >&2
    exit 1
  fi
}

assert_output() {
  local expected="$1"
  shift
  local actual
  actual="$("$@")"
  if [[ "$expected" != "$actual" ]]; then
    echo "Unexpected result for $*" >&2
    diff -u <(printf '%s\n' "$expected") <(printf '%s\n' "$actual") || true
    exit 1
  fi
}

schema() {
  SMARTSEAT_DB_URL="jdbc:postgresql://$address/$1" \
  SMARTSEAT_MIGRATION_USER=smartseat_migration SMARTSEAT_MIGRATION_PASSWORD="$fixture_password" \
    java -jar target/smartseat-migrator.jar "$2"
}

psql -U postgres -v "password=$fixture_password" <<'SQL' >/dev/null
CREATE ROLE legacy_owner LOGIN;
CREATE ROLE smartseat_migration LOGIN PASSWORD :'password';
CREATE ROLE smartseat_runtime LOGIN PASSWORD :'password';
CREATE DATABASE bootstrap;
CREATE DATABASE legacy OWNER legacy_owner;
CREATE DATABASE divergent OWNER legacy_owner;
SQL

for database in legacy divergent; do
  psql -U legacy_owner "$database" < fixtures/legacy.sql >/dev/null
done
if [[ -n "${SMARTSEAT_FIXTURE_DUMP:-}" ]]; then
  (set -o noclobber; docker exec "$container" pg_dump -Fc -U postgres legacy > "$SMARTSEAT_FIXTURE_DUMP")
fi
for database in bootstrap legacy divergent; do
  psql -U postgres "$database" -v migration_role=smartseat_migration \
    -v runtime_role=smartseat_runtime < roles.sql >/dev/null
done

psql -U postgres divergent -c 'ALTER TABLE public.seat ADD COLUMN drift text' >/dev/null
reject schema divergent baseline-legacy
reject schema legacy migrate
assert_output "" psql -U postgres divergent -c "SELECT to_regclass('smartseat_migrations.flyway_schema_history')"

schema bootstrap migrate
assert_output 35 psql -U smartseat_runtime bootstrap -c 'SELECT seconds FROM public.duration WHERE id = 1'
assert_output 0 psql -U smartseat_runtime bootstrap -c 'SELECT (SELECT count(*) FROM seat) + (SELECT count(*) FROM users) + (SELECT count(*) FROM history)'

schema legacy baseline-legacy
assert_output '1|BASELINE' psql -U postgres legacy -c 'SELECT version, type FROM smartseat_migrations.flyway_schema_history'
psql -U postgres legacy <<'SQL' >/dev/null
CREATE FUNCTION public.reject_test_migration() RETURNS event_trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'fixture failure before commit';
END
$$;
CREATE EVENT TRIGGER reject_test_migration ON ddl_command_end
    WHEN TAG IN ('ALTER TABLE') EXECUTE FUNCTION public.reject_test_migration();
SQL
reject schema legacy migrate
assert_output '1' psql -U postgres legacy -c "SELECT count(*) FROM smartseat_migrations.flyway_schema_history WHERE success"
assert_output '47' psql -U smartseat_runtime legacy -c 'SELECT seconds FROM public.duration WHERE id = 1'
assert_output '' psql -U postgres legacy -c "SELECT column_name FROM information_schema.columns WHERE table_name = 'seat' AND column_name = 'lastacceptedoccupancy'"
psql -U postgres legacy -c 'DROP EVENT TRIGGER reject_test_migration; DROP FUNCTION public.reject_test_migration()' >/dev/null

schema legacy migrate
schema legacy migrate
assert_output '47' psql -U smartseat_runtime legacy -c 'SELECT seconds FROM public.duration WHERE id = 1'
assert_output 'smartseat_migration' psql -U postgres legacy -c "SELECT pg_get_userbyid(relowner) FROM pg_class WHERE oid = 'public.history_id_seq'::regclass"
assert_output '2' psql -U smartseat_runtime legacy -q -c "INSERT INTO public.history (seat_id, endedat, timepassed) VALUES (2, '2026-01-03 12:00:00', 11) RETURNING id"
reject psql -U smartseat_runtime legacy -c 'CREATE TABLE public.forbidden (id integer)'
reject psql -U smartseat_runtime legacy -c 'ALTER TABLE public.history ADD COLUMN forbidden integer'
reject psql -U smartseat_runtime legacy -c 'SET ROLE smartseat_migration'
reject psql -U smartseat_runtime legacy -c 'SELECT * FROM smartseat_migrations.flyway_schema_history'
echo 'PostgreSQL bootstrap, legacy baseline, rollback and role handoff passed'
