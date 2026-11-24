# Proposal

## Why

SmartSeat cannot currently determine whether an idle sensor is still powered and reachable because the Pico only publishes while motion is active. A typed MQTT envelope, implicit liveness from every valid message, and a fallback heartbeat will let administrators detect unreachable sensors without adding another MQTT channel or coupling device health to seat occupancy.

## What Changes

- Introduce a strict `pico-data` envelope containing exactly `messageType` and `data`, with `motion` and `heartbeat` as the first supported message types, while retaining the existing flat motion parser behind a deployment setting.
- Treat valid, non-retained enveloped messages for a configured seat as timestamped liveness evidence; while legacy compatibility is enabled, present sensors that have not yet sent an envelope as `ONLINE` without requiring prior traffic.
- Require the Pico to publish a heartbeat only when no motion message has satisfied the liveness interval, while continuing the existing motion refresh and reconnect behavior.
- Derive `UNKNOWN`, `ONLINE`, `STALE`, and `OFFLINE` sensor-health states from configurable age thresholds without changing seat occupancy or history.
- Add an accessible administrative dashboard element that shows each sensor's health state and last-seen age and updates without a page reload.
- Support a coordinated transition in which the extended parser can accept the existing flat motion payload while devices are upgraded and can reject it through configuration without removing the compatibility code.

## Capabilities

### New Capabilities

- `sensor-health-monitoring`: Defines liveness evidence, last-seen handling, health-state thresholds, realtime status delivery, and the independence of sensor health from seat occupancy.

### Modified Capabilities

- `sensor-ingestion`: Extends the existing parser with the typed `messageType`/`data` envelope, safely dispatches motion and heartbeat messages, and retains configurable flat-motion compatibility.
- `device-operation`: Requires enveloped publications and a fallback heartbeat when no motion publication has recently supplied liveness evidence.
- `administration-and-access-control`: Adds an accessible, responsive sensor-health view to the administrative dashboard.

## Impact

The change affects the Pico firmware message formatter, publication scheduler, configuration, diagnostics, and controller tests; the Quarkus MQTT parser, runtime sensor-health state and timing logic, realtime delivery, DTOs, configuration, and tests; and the administrative dashboard HTML, JavaScript, CSS, and frontend tests. The MQTT topic remains `pico-data`, no new broker channel or dependency is introduced, and seat lifecycle timeout semantics remain unchanged. Firmware and backend still require a backend-first staged rollout because the current backend does not understand envelopes. Server-side administrator authorization and preservation of health timestamps across backend restarts are deferred to separate changes.
