# quarkus-java

This project uses Quarkus, the Supersonic Subatomic Java Framework.

If you want to learn more about Quarkus, please visit its website: <https://quarkus.io/>.

## Sensor protocol, health, and rollout

All current devices publish non-retained QoS 1 messages on the single `pico-data`
topic. The accepted envelope schemas are exact; additional or missing properties,
unknown message types, `motion=false`, and the older `status` shape are rejected:

```json
{"messageType":"motion","data":{"id":"2","motion":true}}
```

```json
{"messageType":"heartbeat","data":{"id":"2"}}
```

During a backend-first migration, `smartseat.sensor.accept-flat-motion=true` also
accepts only the exact previous shape `{"id":"2","motion":true}`. Each accepted
flat message logs a seat identifier as legacy-use telemetry and continues occupancy
processing. It does not opt that sensor into age-based health. Keep this parser branch
in the code when the setting is false so compatibility can be re-enabled for rollback.

The related backend settings use ISO-8601 durations:

| Setting | Default | Purpose |
| --- | --- | --- |
| `smartseat.sensor.accept-flat-motion` | `false` | Enable the exact flat-motion compatibility branch |
| `smartseat.sensor.online-threshold` | `PT20S` | Maximum age reported as `ONLINE` |
| `smartseat.sensor.offline-threshold` | `PT35S` | Age above which a sensor is `OFFLINE` |
| `smartseat.sensor.device-liveness-interval` | `PT10S` | Deployed firmware `LIVENESS_INTERVAL_MS` |
| `smartseat.sensor.liveness-safety-margin` | `PT5S` | Positive margin beyond three liveness opportunities |

Configuration startup enforces positive ordered thresholds and
`offline >= 3 * device-liveness-interval + liveness-safety-margin`. With the defaults,
35 seconds covers three ten-second opportunities plus five seconds. Backend reception
time is authoritative. `lastSeenAt` and the envelope-seen marker live only in memory
and reset on every application restart.

While compatibility is enabled, every configured sensor that has not sent an envelope
in the current backend process appears `ONLINE`/green even without evidence or a
timestamp. Its first accepted envelope changes it to evidence-based `ONLINE`, `STALE`,
or `OFFLINE` evaluation. With compatibility disabled, a sensor without runtime evidence
is `UNKNOWN`. Sensor health never starts, refreshes, releases, or completes occupancy.

Roll out in this order:

1. Clear any retained `pico-data` value using a privately configured broker client;
   do not put credentials in commands, captures, or documentation.
2. Deploy the backend with flat compatibility enabled before deploying envelope-only firmware.
3. Upgrade devices incrementally and observe the `Accepted legacy flat motion for seat …`
   telemetry until it remains absent for the agreed observation period.
4. Optionally set `smartseat.sensor.accept-flat-motion=false`, restart the backend, and
   verify envelope-only traffic. The compatibility code remains available.
5. To roll back, re-enable compatibility first and then restore older firmware if needed.
   Never run envelope-only devices against the former flat-only backend.

The existing `/ws/seats` endpoint remains the only realtime WebSocket. Its array-shaped
snapshot keeps every existing seat field and adds `sensorHealthState` plus nullable
`sensorLastSeenAt` to each seat. Connections and reconnections receive a complete
combined snapshot; accepted sensor messages, health-boundary transitions, and seat
changes publish another complete snapshot. The dashboard reloads history-backed
leaderboard analytics only when seat or occupancy fields change. A WebSocket outage is
shown separately and does not rewrite the last known device-health states. The endpoint
keeps the dashboard's existing access behavior and does not introduce or claim new
server-side WebSocket authorization.

## Running the application in dev mode

You can run your application in dev mode that enables live coding using:

```shell script
./mvnw quarkus:dev
```

Dev mode uses a disposable H2 database and a demo catalog. Set
`SMARTSEAT_DEV_MQTT_ENABLED=true` and supply the MQTT settings below to test a broker
connection in dev mode. The Dev UI is available at <http://localhost:8080/q/dev/>.

## Packaging and running the application

Build the production JAR with `./mvnw verify`. Run it with
`java -jar target/quarkus-java-1.0-SNAPSHOT-runner.jar` after migrating the PostgreSQL
database. The production process validates the schema and rejects the synthetic-history
endpoint.

| Runtime environment variable | Value |
| --- | --- |
| `SMARTSEAT_DB_URL` | PostgreSQL JDBC URL |
| `SMARTSEAT_DB_USER`, `SMARTSEAT_DB_PASSWORD` | Runtime database role and credential |
| `SMARTSEAT_MQTT_HOST`, `SMARTSEAT_MQTT_PORT` | Broker host and port. The port defaults to 1883 |
| `SMARTSEAT_MQTT_USER`, `SMARTSEAT_MQTT_PASSWORD` | Broker subscriber credentials |

## Local production-mode Compose

Create an ignored `.env` in this directory with values for
`SMARTSEAT_LOCAL_DB_ADMIN_PASSWORD`, `SMARTSEAT_MIGRATION_PASSWORD`,
`SMARTSEAT_DB_PASSWORD`, `SMARTSEAT_MQTT_HOST`, `SMARTSEAT_MQTT_USER`, and
`SMARTSEAT_MQTT_PASSWORD`. Set `SMARTSEAT_MQTT_PORT` for a broker on a different port.
On Docker Desktop, use `host.docker.internal` for a broker running on your host.
Run `docker compose up --build -d app`. PostgreSQL provisions the roles on a fresh
volume and Compose waits for a successful migration before starting the application.
An existing database requires the legacy migration steps in the
[delivery runbook](../../deployment/leocloud/README.md).

## Health and occupancy recovery

| Endpoint | Fails when |
| --- | --- |
| `/q/health/live` | The sensor consumer was running and has stopped for good. Only a restart fixes this |
| `/q/health/ready` | The database is unavailable |
| `/q/health/group/mqtt` | The broker is not connected, or the sensor consumer has stopped for good |

Broker and database outages keep `/q/health/live` healthy, also when the application
starts before the broker. The dashboard and historical reads remain available during
broker outages.

A sensor message that cannot be processed is dropped, and processing continues with the
next one. Sensors report again within ten seconds, so there is no retry. The log contains
one `Processing failed` error per seat and one `Processing recovered` entry after the next
success. If a message takes longer than one second, messages that waited behind it are
dropped as well, for five seconds after a failure and one second after a success.
Otherwise old motion would count as current. In production, a database connection that
does not answer for 15 seconds fails. This limit applies to every query.

An active interval whose last accepted observation is missing or inconsistent
appears as `UNKNOWN`. Fresh motion starts a new interval and archives the former
timing in `incomplete_occupancy` for operator review. To resolve it explicitly,
submit `POST /api/seat/{id}/occupancy` over HTTPS with JSON fields `state`
(`FREE` or `OCCUPIED`), `username`, and `password` for an existing administrator.

## Creating a native executable

You can create a native executable using:

```shell script
./mvnw package -Dnative
```

Or, if you don't have GraalVM installed, you can run the native executable build in a container using:

```shell script
./mvnw package -Dnative -Dquarkus.native.container-build=true
```

You can then execute your native executable with: `./target/quarkus-java-1.0-SNAPSHOT-runner`

If you want to learn more about building native executables, please consult <https://quarkus.io/guides/maven-tooling>.

## Related Guides

- Hibernate ORM ([guide](https://quarkus.io/guides/hibernate-orm)): Define your persistent model with Hibernate ORM and
  Jakarta Persistence
- REST ([guide](https://quarkus.io/guides/rest)): A Jakarta REST implementation utilizing build time processing and
  Vert.x. This extension is not compatible with the quarkus-resteasy extension, or any of the extensions that depend on
  it.
- JDBC Driver - H2 ([guide](https://quarkus.io/guides/datasource)): Connect to the H2 database via JDBC
- REST Jackson ([guide](https://quarkus.io/guides/rest#json-serialisation)): Jackson serialization support for Quarkus
  REST. This extension is not compatible with the quarkus-resteasy extension, or any of the extensions that depend on it

## Provided Code

### Hibernate ORM

Create your first JPA entity

[Related guide section...](https://quarkus.io/guides/hibernate-orm)

### REST

Easily start your REST Web Services

[Related guide section...](https://quarkus.io/guides/getting-started-reactive#reactive-jax-rs-resources)

## Live occupancy chart

`GET /api/dashboard/history/occupancy/live` returns the application-local
`date` and `timeZone`, the server instant `asOf`, and the next application's
midnight as `nextDay`. The `hourRanges` use absolute instants and local hour
numbers (0 to 23). A clock change can skip or repeat a local hour. Each seat
includes its ID, name, nullable `occupiedSince`, and a 24-element
`completedSeconds` array indexed by local hour. Active starts and completed
buckets come from one committed database snapshot. The date-based
`GET /api/dashboard/history/occupancy/{date}` still returns completed
occupancy only and returns an empty array when the date has no data.

The public chart refreshes its live data on meaningful seat WebSocket changes
and advances elapsed active utilization in the browser every five seconds.

## Sensor availability history

Apply V5 after V4 with the migration role before starting the validating backend.
Use db/roles.sql with the existing migration and runtime role names to reconcile
ownership, DML and sequence grants. Deploy the API and dashboard together.
Use one recording backend instance. No firmware or MQTT payload changes are needed.

Existing dashboard accounts are administrators. Set SMARTSEAT_ADMIN_USERS to
a comma-separated list to restrict history to selected usernames. Use
SMARTSEAT_SECURE_COOKIE=true behind a TLS terminating proxy. The HttpOnly
session expires after eight hours or on process restart.

The dashboard offers today and six previous dates in smartseat.time-zone.
The backend clips and deletes old intervals on startup and on the first
evaluation of a new local day. Midnight boundaries account for clock changes.
The first rollout has no backfill. Missing evidence, compatibility-only status
and downtime appear as unknown. An abrupt shutdown can lose up to one ten-second
checkpoint period of coverage under normal scheduling. Online percentage uses
online, stale and offline time as its denominator. Unknown time is excluded.

For rollback restore backend and dashboard together, keep both V5 tables and
stop the writer. Close any open rows at the last confirmed checkpoint or their
start, whichever is later. Until recording resumes, schedule daily deletion of
rows ending by the oldest retained midnight and advance remaining older starts
to that midnight in a single transaction using the configured time zone.
