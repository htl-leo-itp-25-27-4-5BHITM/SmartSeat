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

> **_NOTE:_**  Quarkus now ships with a Dev UI, which is available in dev mode only at <http://localhost:8080/q/dev/>.

## Packaging and running the application

The application can be packaged using:

```shell script
./mvnw package
```

It produces the `quarkus-run.jar` file in the `target/quarkus-app/` directory.
Be aware that it’s not an _über-jar_ as the dependencies are copied into the `target/quarkus-app/lib/` directory.

The application is now runnable using `java -jar target/quarkus-app/quarkus-run.jar`.

If you want to build an _über-jar_, execute the following command:

```shell script
./mvnw package -Dquarkus.package.jar.type=uber-jar
```

The application, packaged as an _über-jar_, is now runnable using `java -jar target/*-runner.jar`.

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
