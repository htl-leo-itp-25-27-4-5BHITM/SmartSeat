#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 4 && $# != 5 ]]; then
    echo 'Usage: bash rehearse-restore.sh ENCRYPTED_ARCHIVE PASSPHRASE_FILE APP_DIGEST MIGRATOR_IMAGE [LEGACY_FALLBACK]' >&2
    exit 2
fi

archive=$1
key=$2
image=$3
migrator=$4
legacy_fallback=''
if [[ $# == 5 ]]; then legacy_fallback=$5; fi
if [[ ! -s "$archive" || ! -s "$key" || ! "$image" =~ (^|@)sha256:[a-f0-9]{64}$ ]]; then
    echo 'A backup, its passphrase file and an immutable application image are required.' >&2
    exit 2
fi

root=$(cd -- "$(dirname -- "$0")/../.." && pwd)
network="smartseat-restore-$(openssl rand -hex 5)"
db="$network-db"
app="$network-app"
broker="$network-mqtt"
export POSTGRES_PASSWORD="$(openssl rand -hex 24)"
export SMARTSEAT_DB_PASSWORD="$(openssl rand -hex 24)"
export SMARTSEAT_MIGRATION_PASSWORD="$(openssl rand -hex 24)"
export SMARTSEAT_MQTT_PASSWORD="$(openssl rand -hex 24)"
cleanup() {
    docker rm -f "$app" "$broker" "$db" >/dev/null 2>&1 || true
    docker network rm "$network" >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker image inspect "$image" "$migrator" node:24-bookworm-slim postgres:16 eclipse-mosquitto:2.0.20 >/dev/null
if [[ -n "$legacy_fallback" ]]; then docker image inspect "$legacy_fallback" >/dev/null; fi
docker network create --internal "$network" >/dev/null
docker run --name "$db" --network "$network" -d -e POSTGRES_PASSWORD postgres:16 >/dev/null
for (( attempt = 0; attempt < 30; attempt++ )); do
    if docker exec "$db" pg_isready -h 127.0.0.1 -U postgres >/dev/null 2>&1; then break; fi
    sleep 1
done

sql() {
    docker exec -i "$db" psql -X -qAt -v ON_ERROR_STOP=1 -U postgres smartseat_restore "$@"
}

docker exec "$db" psql -X -q -v ON_ERROR_STOP=1 -U postgres -c 'CREATE ROLE legacy_owner LOGIN'
docker exec "$db" createdb -U postgres -O legacy_owner smartseat_restore
sql -v "db_password=$SMARTSEAT_DB_PASSWORD" -v "migration_password=$SMARTSEAT_MIGRATION_PASSWORD" <<'SQL'
CREATE ROLE smartseat_runtime LOGIN PASSWORD :'db_password';
CREATE ROLE smartseat_migration LOGIN PASSWORD :'migration_password';
SQL
started=$(date +%s)
gpg --batch --pinentry-mode loopback --passphrase-file "$key" --decrypt "$archive" |
    docker exec -i "$db" pg_restore -U postgres --no-owner --no-acl --role=legacy_owner --exit-on-error -d smartseat_restore
echo "Restored backup in $(( $(date +%s) - started )) seconds."

fingerprint() {
    sql <<'SQL' | sha256sum | cut -d ' ' -f1
SELECT row_to_json(s) FROM (
    SELECT id,location_id,name,unoccupied,occupiedsince,mapx,mapy FROM seat ORDER BY id
) s;
SELECT row_to_json(l) FROM (SELECT * FROM seatlocation ORDER BY id) l;
SELECT row_to_json(u) FROM (SELECT * FROM users ORDER BY id) u;
SELECT row_to_json(h) FROM (SELECT * FROM history ORDER BY id) h;
SELECT row_to_json(d) FROM (SELECT * FROM duration ORDER BY id) d;
SQL
}

before=$(fingerprint)
sql -v migration_role=smartseat_migration -v runtime_role=smartseat_runtime \
    <"$root/project/quarkus-java/db/roles.sql" >/dev/null

export SMARTSEAT_DB_URL="jdbc:postgresql://$db:5432/smartseat_restore"
export SMARTSEAT_MIGRATION_USER=smartseat_migration
schema() {
    docker run --rm --network "$network" -e SMARTSEAT_DB_URL -e SMARTSEAT_MIGRATION_USER \
        -e SMARTSEAT_MIGRATION_PASSWORD "$migrator" "$1" >/dev/null
}
if [[ -z $(sql -c "SELECT to_regclass('smartseat_migrations.flyway_schema_history')") ]]; then
    schema baseline-legacy
else
    test -z "$legacy_fallback" || { echo 'A legacy fallback requires a pre-baseline backup.' >&2; exit 2; }
    sql -c 'ALTER TABLE smartseat_migrations.flyway_schema_history OWNER TO smartseat_migration' >/dev/null
fi

export SMARTSEAT_DB_USER=smartseat_runtime SMARTSEAT_MQTT_HOST="$broker"
export SMARTSEAT_MQTT_USER=restore-fixture
export SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION="${SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION:-false}"
if [[ "$SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION" != false && "$SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION" != true ]]; then
    echo 'SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION must be true or false.' >&2
    exit 2
fi
docker run --name "$broker" --network "$network" -e SMARTSEAT_MQTT_PASSWORD \
    --entrypoint sh -d eclipse-mosquitto:2.0.20 -ec '
mosquitto_passwd -b -c /tmp/passwd restore-fixture "$SMARTSEAT_MQTT_PASSWORD"
chown mosquitto:mosquitto /tmp/passwd
printf "listener 1883\nallow_anonymous false\npassword_file /tmp/passwd\n" >/tmp/broker.conf
exec mosquitto -c /tmp/broker.conf
' >/dev/null
IFS='|' read -r known_date known_seat known_count < <(sql -c "
    SELECT endedat::date, seat_id, count(*) FROM history WHERE endedat::date < CURRENT_DATE AND seat_id IS NOT NULL
    GROUP BY endedat::date, seat_id ORDER BY endedat::date DESC, seat_id LIMIT 1
")
test -n "$known_count"

verify_app() {
    docker run --name "$app" --network "$network" -d -e SMARTSEAT_DB_URL -e SMARTSEAT_DB_USER \
        -e SMARTSEAT_DB_PASSWORD -e SMARTSEAT_MQTT_HOST -e SMARTSEAT_MQTT_USER \
        -e SMARTSEAT_MQTT_PASSWORD -e SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION "$1" >/dev/null
    docker run --rm --network "$network" -e "ORIGIN=http://$app:8080" -e "DATE=$known_date" \
        -e "SEAT=$known_seat" -e "COUNT=$known_count" node:24-bookworm-slim node -e '
const until = Date.now() + 40000;
while (Date.now() < until) {
    try {
        const request = path => fetch(process.env.ORIGIN + path, {signal: AbortSignal.timeout(3000)});
        if ((await request("/q/health/ready")).ok && (await request("/dashboard.html")).ok) {
            const rows = await (await request("/api/dashboard/history/count/" + process.env.DATE)).json();
            if (rows.some(row => row.seat_id === +process.env.SEAT && row.count === +process.env.COUNT)) process.exit(0);
        }
    } catch {}
    await new Promise(resolve => setTimeout(resolve, 500));
}
process.exit(1);
'
    test "$before" = "$(fingerprint)"
    docker rm -f "$app" >/dev/null
}

if [[ -n "$legacy_fallback" ]]; then
    sql <<'SQL'
CREATE FUNCTION public.fixture_reject_migration() RETURNS event_trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT FROM pg_event_trigger_ddl_commands() WHERE object_identity = 'public.incomplete_occupancy') THEN
        RAISE EXCEPTION 'fixture failure in the final migration';
    END IF;
END
$$;
CREATE EVENT TRIGGER fixture_reject_migration ON ddl_command_end
    WHEN TAG IN ('CREATE TABLE') EXECUTE FUNCTION public.fixture_reject_migration();
SQL
    if schema migrate; then
        echo 'The injected migration failure unexpectedly succeeded.' >&2
        exit 1
    fi
    test "$(sql -c 'SELECT max(version) FROM smartseat_migrations.flyway_schema_history WHERE success')" = 1
    test "$(sql -c "SELECT count(*) FROM information_schema.columns WHERE table_name = 'seat' AND column_name = 'lastacceptedoccupancy'")" = 0
    sql -c 'DROP EVENT TRIGGER fixture_reject_migration; DROP FUNCTION public.fixture_reject_migration()'
    verify_app "$legacy_fallback"
    echo 'Pre-cutover fallback served the restored history after the transaction rolled back.'
fi

schema migrate
verify_app "$image"
sql -c "SELECT 'Migrated schema: ' || max(version) FROM smartseat_migrations.flyway_schema_history WHERE success"
echo 'Catalog, history, accounts, configuration and active timing fingerprints match.'
