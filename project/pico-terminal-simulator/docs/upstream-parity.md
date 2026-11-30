# Upstream MQTT parity matrix

The archived OpenSpec change [`harden-admin-sensor-lifecycle`](../../../openspec/changes/archive/2026-11-30-harden-admin-sensor-lifecycle/) defines the upstream contract used by this simulator. The initial review used its proposal, design, all four delta specifications, task list, the final firmware controller and host tests, and the backend parser and health configuration. A final parity recheck on 2026-11-24 found no contract revision requiring fixture changes. Its physical-hardware acceptance task 4.3 requires a separate run with a Pico and broker.

| Concern | Required simulator parity | Upstream evidence | Simulator fixture/check |
| --- | --- | --- | --- |
| Topic | Only `pico-data` | `main.cpp` calls `mqtt_publish(..., "pico-data", ...)`; ingestion is `@Incoming("pico-data")` | `PublicationRequest.TOPIC`; byte-level contract tests |
| QoS | QoS 1 | Firmware publish argument `1`; backend tests use `AT_LEAST_ONCE` | `PublicationRequest.QOS = 1`; broker subscriber assertions |
| Retain | Always `false` | Firmware publish retain argument `0`; backend rejects retained input | `PublicationRequest.RETAIN = false`; broker subscriber assertions |
| Motion envelope | `{"messageType":"motion","data":{"id":"<id>","motion":true}}` | Firmware formatter, `SensorMessage.parse`, upstream specs and host tests | Complete UTF-8 byte comparison |
| Heartbeat envelope | `{"messageType":"heartbeat","data":{"id":"<id>"}}` | Firmware formatter, `SensorMessage.parse`, upstream specs and host tests | Complete UTF-8 byte comparison |
| Legacy compatibility | Only `{"id":"<id>","motion":true}` when explicitly selected | Backend's guarded exact flat branch; `status` remains rejected | Separate legacy mode; no heartbeat/envelope path |
| Motion refresh | Default 5 seconds while motion remains active | `MOTION_REFRESH_MS 5000`; controller host tests | `PT5S` default and deterministic deadline tests |
| Liveness | Default 10 seconds in envelope mode | `LIVENESS_INTERVAL_MS 10000`; backend `device-liveness-interval=PT10S` | `PT10S` default and deterministic deadline tests |
| Success point | Only PUBACK advances liveness | Firmware `published` callback updates `next_liveness`; queue acceptance only logs | Separate queued/PUBACK events; only current PUBACK updates deadline |
| Priority | Motion wins a shared refresh/liveness deadline | Firmware evaluates motion before heartbeat; upstream host test | Single evaluation selects current motion and suppresses heartbeat |
| In flight | At most one publication per session | Firmware `Publication.pending` guard | Controller in-flight guard and Paho max-inflight 1 |
| Reconnect | Publish current motion, otherwise envelope heartbeat; inactive legacy emits nothing | Firmware samples current GPIO on connection; upstream design | Fresh session derives publication from current simulated state |
| Recovery | Initial 1-second exponential retry capped at 30 seconds | `RETRY_INITIAL_MS 1000`, `RETRY_CAP_MS 30000` | Controller retry deadlines and deterministic tests |
| No replay | No offline sampling queue and no failed/unacknowledged replay | Firmware clears session context; upstream tests discard offline pulse and stale callbacks | Fresh clean Paho client per session, memory persistence, buffering off, generation-gated callbacks |
| Diagnostics | Routine successes quiet at INFO; PUBACK is broker acknowledgment only | Firmware logging tests and upstream design | Structured INFO/DEBUG sink and sanitized NDJSON evidence |

The backend defaults (`ONLINE <= PT20S`, `STALE <= PT35S`, `OFFLINE > PT35S`) are acceptance observations rather than simulator publication settings. Heartbeats update health only; they do not alter occupancy or history.
