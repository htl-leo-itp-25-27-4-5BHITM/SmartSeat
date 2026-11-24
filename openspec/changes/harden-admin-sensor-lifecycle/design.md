# Design

## Context

See `proposal.md` for motivation and the four delta specs for observable behavior. The Pico currently publishes flat, non-retained motion messages on `pico-data`, refreshes them every five seconds only while motion is active, and permits one in-flight publication. The Quarkus consumer parses that single shape and immediately forwards accepted motion to `SeatRepository`; no durable device-liveness timestamp or sensor-health model exists.

Both public and administrative pages currently consume the seat snapshot from `/ws/seats`. The administrative handler also reloads analytics on each seat update, so sending ten-second health traffic through that channel would create unrelated work. The baseline maps one Pico to one configured seat identifier, and the existing inactivity timeout remains authoritative for occupancy.

## Goals / Non-Goals

**Goals:**

- Keep motion and heartbeat traffic on the existing MQTT topic while making message dispatch explicit and extensible.
- Minimize heartbeat traffic by letting any successfully published motion message satisfy the current liveness interval.
- Derive status consistently from backend-controlled runtime timestamps and an injectable clock.
- Deliver timely health updates through the existing seat realtime connection while preventing health-only updates from reloading administrative analytics.
- Permit a backend-first migration with observable, configurable legacy compatibility.

**Non-Goals:**

- Proving that missing traffic specifically means power removal; Wi-Fi, broker, and network failures remain indistinguishable at the sensor-health level.
- Changing occupancy timeout, history completion, offline motion replay, device provisioning, or the one-device-per-seat baseline.
- Adding MQTT Last Will, a second MQTT topic, remote firmware management, notifications, or historical uptime analytics.
- Changing the existing administrator login or authorization behavior; this change does not introduce a server-recognized session or a new authorization boundary for the health interface.
- Preserving sensor-health timestamps or envelope-detection state across backend restarts; production persistence and non-destructive schema migration belong to a separate change.

## Decisions

### 1. Use a strict two-property envelope on `pico-data`

The final wire format is:

```json
{"messageType":"motion","data":{"id":"2","motion":true}}
```

or:

```json
{"messageType":"heartbeat","data":{"id":"2"}}
```

The backend first validates that the root has exactly `messageType` and object-valued `data`, then dispatches to a type-specific validator. Each data object is also strict: motion accepts only `id` and `motion`, heartbeat only `id`. Both retain the existing positive numeric-or-digit-string identifier compatibility. Unknown types and extra fields are rejected without updating occupancy or liveness.

`messageType` was chosen over a hyphenated field because it maps directly to Java and JavaScript names while remaining explicit. A separate MQTT topic was rejected because every valid application message already proves recent reachability and the user wants one channel. A top-level protocol version was rejected for now because the requested envelope contains exactly two properties and the shape plus message type distinguish the new contract; later incompatible evolution can introduce a new message type or a deliberately coordinated envelope revision.

### 2. Share one firmware publication scheduler and suppress redundant heartbeats

Add a configurable liveness interval with a ten-second default. The firmware tracks the last broker-acknowledged supported publication within the current MQTT session. A motion publication has priority and, when acknowledged, moves the next liveness deadline. If the deadline arrives without such a publication, the scheduler queues a heartbeat. It keeps one bounded in-flight publication and records its kind, refresh flag, and session so stale callbacks cannot update the current schedule.

On MQTT connection, the Pico samples the input and immediately sends a motion envelope when active or a heartbeat when inactive. Disconnect clears session-local deadlines and pending context. Failed or unacknowledged messages are never stored for replay; connection recovery and later attempts use current state. Broker acknowledgment is used only to schedule the next attempt and is not described as backend-processing confirmation.

An independent heartbeat timer that fires even during five-second motion refreshes was rejected as unnecessary traffic. Treating publication queue acceptance as success was rejected because a later QoS acknowledgment failure would incorrectly postpone liveness attempts.

### 3. Extend the parser and dispatch before applying domain behavior

Extend the existing parsing boundary with a strict envelope parser and explicit motion and heartbeat data types. When the legacy compatibility setting is enabled, the same boundary also accepts only the exact previous flat motion shape. `SensorService` acknowledges every consumed MQTT message as it does today, but calls domain services only after the applicable complete contract and configured seat mapping are valid. Accepted enveloped motion first records timestamped liveness and then invokes the existing occupancy path in one backend processing operation; heartbeat records timestamped liveness only. Accepted flat motion continues the occupancy path and legacy-use telemetry. Retained input never reaches any domain path.

This keeps wire concerns out of repositories and prevents a syntactically valid heartbeat from accidentally refreshing occupancy. One parser entry point is retained, but envelope and legacy branches use separate strict shapes rather than one DTO with optional fields that would allow invalid combinations such as heartbeat-plus-motion.

### 4. Keep authoritative health state in the current backend runtime

Keep a nullable UTC `lastSeenAt` and an envelope-seen marker for each configured seat in backend runtime state. No health enum is stored. A sensor-health service uses the injected backend `Clock` to derive normal envelope-aware health:

- `UNKNOWN` when legacy compatibility is disabled and no timestamp exists;
- `ONLINE` when age is at most the configured online threshold, default 20 seconds;
- `STALE` when age is above 20 seconds and at most the configured offline threshold, default 35 seconds;
- `OFFLINE` when age exceeds 35 seconds.

While legacy compatibility is enabled, every configured sensor that has not sent an envelope during the current backend process is deliberately presented as `ONLINE` with nullable `lastSeenAt`, even if it has never sent any message. Flat motion may update its displayed receipt time but does not opt the sensor into age-based health. The first valid envelope marks that sensor as envelope-aware, after which its state follows `lastSeenAt` and the configured thresholds. A backend restart clears both runtime values and therefore returns all sensors to the compatibility-mode `ONLINE` state until envelopes arrive again.

Configuration validation requires positive ordered thresholds and an offline threshold at least three times the configured device liveness interval plus a positive safety margin; with the defaults, 35 seconds equals three ten-second opportunities plus a five-second margin. Backend receipt time is authoritative, avoiding dependence on a Pico wall clock. A scheduled check detects age-boundary transitions for envelope-aware sensors, and accepted messages update runtime state before realtime publication.

Runtime-only state was chosen for this change because the current deployment recreates its schema and restart durability is explicitly deferred. Updating the seat's occupancy timestamp remains rejected because liveness and occupancy have different meanings. A later persistence change must preserve `lastSeenAt` and the envelope-seen marker together and define their migration behavior.

### 5. Extend the existing seat realtime snapshot with sensor health

Keep `/ws/seats` as the single realtime endpoint. Its existing array-shaped seat snapshot gains additive `sensorHealthState` and nullable ISO 8601 `sensorLastSeenAt` fields on every configured seat entry. Existing identifiers, display names, occupancy fields, location data, and array shape remain unchanged so consumers that do not use health can ignore the new fields. On connect or reconnect the endpoint sends one complete current combined snapshot; accepted sensor messages, health-age transitions, and seat-domain changes send another current combined snapshot. The endpoint follows the dashboard's existing access behavior. This change does not create a server-side session, add handshake authorization, or claim that unauthenticated network clients are rejected.

The dashboard renders a sensor-health panel with a summary plus one textual row per seat. Color may reinforce but never replace `UNKNOWN`, `ONLINE`, `STALE`, or `OFFLINE`. The browser derives a human-readable age from the absolute timestamp and refreshes that label locally; reconnect obtains a fresh authoritative snapshot. WebSocket loss is shown separately from sensor health so a broken dashboard connection does not mislabel every device.

Because heartbeat-frequency snapshots use the shared endpoint, public seat clients also receive the additive health updates. This is an accepted consequence of retaining one realtime channel. The administrative handler computes a fingerprint from seat and occupancy fields and reloads leaderboard/history analytics only when that fingerprint changes, never for a health-only timestamp update. A dedicated health WebSocket was rejected because it was not part of the agreed architecture. Polling was rejected because the project already uses realtime snapshots and polling adds detection latency and repeated requests.

### 6. Retain configurable dual-read compatibility

Add an explicit deployment setting that accepts only the exact previous `{"id":"<id>","motion":true}` shape in addition to strict envelopes. The parser code remains available indefinitely, but disabling the setting rejects flat input. Accepted legacy motion continues occupancy and supplies safe legacy-use telemetry; compatibility-mode sensors remain green independently of message age until their first valid envelope. Do not accept the older `status` format in either mode.

Deploying firmware first was rejected because the current backend rejects envelopes. Unconditionally accepting both formats was also rejected: the deployment setting provides an envelope-only mode without requiring removal of the compatibility parser.

## Risks / Trade-offs

- [Firmware and backend are updated in the wrong order] -> Deploy the dual-read backend first, upgrade devices, observe zero legacy traffic, then optionally disable compatibility.
- [One or two delayed packets produce a false alarm] -> Keep `STALE` between `ONLINE` and `OFFLINE` and enforce `offline >= 3 * liveness + positive safety margin` in deployment configuration.
- [Compatibility mode displays a sensor as green before receiving evidence] -> Treat this as an explicit rollout trade-off; use legacy telemetry to finish upgrades and disable compatibility when operators require evidence-based status for every sensor.
- [Backend restart forgets last-seen and envelope-detection state] -> Accept the reset in this change and address non-destructive persistence in a separate change.
- [Broker or backend ingestion failure makes many sensors appear offline] -> Label devices as "not reachable" rather than "unplugged" and keep dependency health/logging available for diagnosis.
- [Ten-second timestamps create realtime load on the shared seat channel] -> Keep health state in narrow runtime records, prevent health-only snapshots from reloading analytics, and measure shared snapshot traffic before considering batching; the current deployment size does not justify a second channel, cache, or broker.
- [Concurrent motion and heartbeat deadlines compete for the single MQTT publication slot] -> Give current motion priority, retain one bounded publication context, and retry liveness from current state after acknowledgment or recovery.
- [Backend accepts a message but runtime-state or occupancy processing fails] -> Publish no successful health update until processing succeeds, log the failure, and allow later current messages to retry.
- [Administrative health data follows the current client-side access behavior] -> Record server-side session and WebSocket authorization as separate security work rather than implying that this change provides it.

## Migration Plan

1. Deploy the extended parser, runtime health service, admin endpoint, and UI with legacy flat-motion compatibility enabled. Every configured sensor starts `ONLINE`/green in compatibility mode, even without prior traffic; accepted flat messages provide migration telemetry, and the first valid envelope moves that sensor to evidence-based age evaluation.
2. Build and test firmware that emits only envelopes, sends motion on active reconnect, sends heartbeat on inactive reconnect, and satisfies the liveness interval with either message type.
3. Upgrade devices incrementally. Verify payload shapes, heartbeat suppression during continuous motion, idle heartbeat cadence, dashboard recovery, and legacy-traffic telemetry for each seat.
4. After every supported device uses envelopes and legacy traffic remains zero for an agreed observation period, optionally disable flat-message compatibility while retaining the parser for rollback. Clear any old retained `pico-data` value before envelope-only enforcement.
5. For rollback, re-enable compatibility and restore the previous firmware as needed. Do not deploy an envelope-only device against the old flat-only backend.

