# Tasks

## 1. Backend protocol and health model

- [x] 1.1 Extend the existing sensor parser with a strict `messageType`/`data` envelope and typed motion and heartbeat payloads while retaining the exact flat-motion branch behind a deployment setting; verify parser tests accept both supported id representations and reject malformed roots, extra fields, unknown types, invalid type-specific data, retained messages, and legacy `status` payloads without poisoning later delivery.
- [x] 1.2 Add backend-runtime `lastSeenAt` and envelope-seen state keyed to configured seats plus configurable online/offline thresholds, expected device liveness interval, positive safety margin, and backend-clock-based `UNKNOWN`, `ONLINE`, `STALE`, and `OFFLINE` derivation; reject configurations where `offline < 3 * liveness + margin`, and verify tests cover every boundary instant, configuration boundaries, timestamp replacement, compatibility-enabled startup as `ONLINE`, compatibility-disabled startup as `UNKNOWN`, first-envelope opt-in to age-based health, and the documented reset on application restart.
- [x] 1.3 Dispatch accepted motion messages to both liveness and the existing occupancy lifecycle while dispatching heartbeats to liveness only; verify integration tests prove heartbeats never start, refresh, release, or complete occupancy and health transitions never directly mutate occupancy or history.
- [x] 1.4 Add the exact flat-motion compatibility setting and safe legacy-use telemetry without scheduling parser removal; verify tests cover compatibility enabled and disabled, all configured sensors starting green without traffic when enabled, flat motion continuing occupancy, first-envelope transition to age-based health, and the older `status` shape remaining rejected in both modes.
- [x] 1.5 Add scheduled health-age transition evaluation for envelope-aware sensors and publish updates only after successful runtime-state and domain processing; verify deterministic clock tests cover online-to-stale-to-offline transitions, immediate recovery from a fresh message, processing failure, duplicate QoS delivery, and compatibility-mode sensors remaining `ONLINE` regardless of age.

## 2. Pico envelope and liveness scheduler

- [x] 2.1 Add the configurable ten-second liveness interval and format motion and heartbeat envelopes on the existing non-retained `pico-data` topic; verify host controller tests compare the complete JSON payloads, topic, QoS, retain flag, and configured seat id, and document the deployed value for backend threshold validation.
- [x] 2.2 Generalize the single in-flight publication context to track message kind, refresh purpose, MQTT session, acknowledgment, and next liveness deadline; verify tests show an acknowledged motion message suppresses the pending heartbeat, current motion has priority at a shared deadline, and stale callbacks cannot advance a new session.
- [x] 2.3 Send current motion immediately after active reconnect or a heartbeat immediately after inactive reconnect, then maintain the liveness guarantee without offline queues; verify deterministic tests cover idle cadence, continuous-motion refresh, motion ending between deadlines, Wi-Fi/MQTT loss, queue rejection, acknowledgment failure, capped recovery, and no replay after reconnect.
- [x] 2.4 Update serial diagnostics for motion and heartbeat queueing, broker acknowledgment, failure, and retry while keeping routine successes quiet and secrets absent; verify captured-log tests distinguish broker acknowledgment from backend processing and contain no reusable credentials.

## 3. Administrative realtime status

- [x] 3.1 Extend the existing `/ws/seats` array snapshot with additive `sensorHealthState` and nullable ISO 8601 `sensorLastSeenAt` fields using the dashboard's unchanged existing access behavior; send a complete combined snapshot on connect/reconnect and after accepted messages or age transitions, and verify endpoint tests validate existing seat fields, identifiers, display names, all four health states, compatibility-mode green status, and reconnect snapshots without claiming new server-side authorization.
- [x] 3.2 Add the responsive dashboard sensor-health panel with a summary, textual state, non-color-only indicators, and locally refreshed last-seen age; verify DOM/frontend tests cover `UNKNOWN`, `ONLINE`, `STALE`, `OFFLINE`, recovery, absent timestamps, escaped seat names, and narrow viewport structure.
- [x] 3.3 Consume sensor-health fields from the shared `/ws/seats` snapshot, reload leaderboard/history analytics only when seat or occupancy fields change, and expose shared dashboard-connection loss independently from device health; verify frontend tests show repeated heartbeat snapshots do not request leaderboard/history data and a WebSocket disconnect does not relabel every sensor.

## 4. Migration, documentation, and end-to-end verification

The software requirements are synced. Task 4.3 remains open pending a
recorded acceptance run with a physical Pico and broker.

- [x] 4.1 Document the envelope and exact flat schemas, liveness and threshold configuration, the invariant `offline >= 3 * liveness + positive safety margin`, backend-first dual-read rollout, green-without-evidence compatibility behavior, runtime-state reset on restart, legacy-traffic observation, retained-message cleanup, optional compatibility disablement, and coordinated rollback; verify all examples match the final firmware and backend configuration names and contain no credentials.
- [x] 4.2 Run the backend unit/integration suite, firmware host-controller suite, and frontend logic tests and resolve regressions; verify the repository's documented Maven, CMake/CTest, and JavaScript test commands all exit successfully.
- [ ] 4.3 Exercise a real Pico and broker through idle operation, continuous motion, unplugging, Wi-Fi loss, broker restart, reconnect, and mixed old/new rollout; verify broker traces show one `pico-data` channel, strict envelopes, suppressed redundant heartbeats, non-retained QoS delivery, and dashboard transitions within the configured thresholds without changing occupancy directly.
- [x] 4.4 Verify both configured modes, observe legacy-use telemetry during a mixed rollout, optionally disable flat-motion compatibility after all devices are upgraded, and run `openspec validate harden-admin-sensor-lifecycle --strict`; verify dual-read and envelope-only operation as applicable and strict OpenSpec validation before declaring the change complete, while retaining the disabled parser branch for rollback.

