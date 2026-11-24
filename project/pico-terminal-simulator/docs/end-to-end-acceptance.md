# Manual real-broker end-to-end acceptance

This procedure validates only the software-visible path:

`simulator -> broker -> existing Quarkus backend -> /ws/seats -> existing dashboard`

It adds no endpoint, topic, protocol, or simulator-specific backend behavior. Use sanitized simulator evidence and separate backend/dashboard observations; never interpret broker PUBACK as proof that the backend processed a message.

## Preparation and baseline

1. Start a real broker (the local anonymous Mosquitto in `../broker/docker-compose.yml` is suitable) and clear any retained value on `pico-data`.
2. Start the existing Quarkus backend with its MQTT connector pointing at that broker. Keep `smartseat.sensor.device-liveness-interval=PT10S`, `online-threshold=PT20S`, `offline-threshold=PT35S`, and positive `liveness-safety-margin=PT5S`, or record equivalent valid deployment overrides.
3. Start the existing dashboard and confirm `/ws/seats` connects. Do not claim new server-side authorization; the endpoint retains the application's existing access behavior.
4. Choose a configured free test seat. Record its seat id/name, occupancy, `occupiedSince`, relevant history count/latest entry, sensor health, `sensorLastSeenAt`, and current `/ws/seats` snapshot. This is the baseline that distinguishes new occupancy history from health-only traffic.
5. Package the simulator and set broker host, port, and test seat through environment variables. Obtain any credentials from a non-committed secret source. Select a new evidence filename.

## Envelope acceptance

1. Start envelope mode while motion is off with `--debug --evidence <new-file>`. Confirm the initial heartbeat appears on the sole `pico-data` topic with QoS 1, `retain=false`, and exact bytes. Confirm `/ws/seats` reports `ONLINE` and a recent timestamp while occupancy and history remain equal to the baseline.
2. Leave the simulator idle. Confirm acknowledged heartbeats follow the configured liveness cadence. Stop traffic long enough to observe `ONLINE -> STALE -> OFFLINE` at the configured backend boundaries. The health change itself must not free/occupy the seat or add history.
3. Allow current traffic again (or reconnect). Confirm a fresh message restores `ONLINE`, updates `sensorLastSeenAt`, and produces a current combined `/ws/seats` snapshot without a page reload.
4. Enter `motion on`. Confirm the exact motion envelope, occupied dashboard state, and a new occupancy start. Keep motion active for more than two refresh intervals; exact motion refreshes must keep occupancy active and suppress redundant heartbeats.
5. Enter `motion off`. Confirm no false/no-motion payload. Wait for the existing backend inactivity rule to release occupancy and complete exactly one history interval. Heartbeats continue to update health without extending or creating occupancy/history.
6. Enter `disconnect`, turn motion on then off entirely while disconnected, wait, and enter `reconnect`. Confirm no offline pulse is replayed; current inactive envelope state produces one fresh heartbeat. Repeat with motion active at reconnect and confirm one fresh current motion publication.
7. Disconnect/reconnect several times with a publication unresolved or a broker outage. Confirm old-session callbacks do not move current deadlines and no failed/unconfirmed packet is replayed. Run `scripts/outage-recovery.ps1`/`.sh` for the locally controlled broker case.
8. Break and restore the browser WebSocket. Confirm dashboard connection loss is presented separately from sensor health, and reconnection receives a full current seat array. Repeated heartbeat-only snapshots must not reload leaderboard/history analytics.

## Mixed rollout

1. Keep `smartseat.sensor.accept-flat-motion=true` for this step. Run one envelope process and one explicit legacy process with distinct configured seat ids (`scripts/mixed-rollout.*`).
2. Capture `pico-data` with an independent subscriber. Confirm the envelope process emits only strict motion/heartbeat envelopes and the legacy process emits only exact flat motion. Confirm one topic, QoS 1, and no retained messages.
3. Confirm legacy traffic continues occupancy and safe legacy-use telemetry. It remains in compatibility-mode health until an envelope is seen. With compatibility disabled, the same flat payload is expected to be rejected; do not treat that expected rejection as a simulator protocol failure.

## Evidence record

Record:

- baseline and final `/ws/seats` snapshots;
- timestamps for `ONLINE`, `STALE`, `OFFLINE`, and recovery;
- occupancy/history before motion, during continuous refresh, after inactivity release, and after heartbeat-only periods;
- WebSocket disconnect/reconnect observations;
- independent MQTT capture showing topic/QoS/retain/exact payloads;
- sanitized NDJSON file reference and run/session ids;
- backend test/config revision and the active `harden-admin-sensor-lifecycle` revision reviewed in `upstream-parity.md`.

Do not store broker credentials, environment dumps, command lines containing secrets, or unsanitized connection objects.
