# Proposal

## Why

SmartSeat's MQTT-to-dashboard behavior currently requires a physical Pico for realistic acceptance, which makes repeatable development, outage testing, and mixed-rollout verification difficult. A cross-platform terminal simulator can exercise the final protocol and timing contract from `harden-admin-sensor-lifecycle` against a real broker without claiming to validate hardware-specific behavior.

## What Changes

- Add a Windows, Linux, and macOS terminal simulator that represents one configured seat per process and connects through the real MQTT broker to the unchanged Quarkus ingestion path and `/ws/seats` dashboard flow.
- Reproduce the final firmware scheduler semantics: strict envelope payloads, non-retained QoS 1 publication on `pico-data`, broker-acknowledged liveness, motion priority, motion refreshes, reconnect publication from current state, and no offline queue or replay.
- Add an explicit legacy mode that emits only the exact former flat motion payload and never invents legacy heartbeats, allowing a mixed flat/envelope rollout to be exercised with separate processes.
- Provide interactive motion, disconnect, reconnect, status, and quit commands plus deterministic built-in/scriptable scenarios for cadence, deadline collisions, outages, reconnect state, mixed rollout, and successive sessions.
- Add secret-safe human diagnostics, optional debug timing, and an optional sanitized machine-readable evidence trace that distinguishes local queueing and broker PUBACK from backend processing.
- Add deterministic unit and contract tests, a real-broker integration test, and a documented simulator-driven end-to-end acceptance flow for health, occupancy, history, recovery, and dashboard behavior.
- Preserve a separate optional hardware acceptance checklist for radio, GPIO, USB serial, power, and real Pico SDK/lwIP callback behavior; simulator results do not satisfy those hardware checks.

## Capabilities

### New Capabilities

- `sensor-simulation`: Defines the simulator's configuration, exact MQTT behavior, scheduling and recovery semantics, interactive and scripted operation, diagnostics/evidence, and software acceptance boundary.

### Modified Capabilities

- `device-operation`: Distinguishes simulator-based protocol and lifecycle acceptance from the physical Pico baseline and its remaining hardware-only acceptance checks.
- `runtime-and-deployment`: Adds repeatable development and acceptance deployment guidance for running the simulator through a real MQTT broker without adding a topic, backend endpoint, or alternate protocol.

## Impact

The change adds a standalone Java 21 command-line application and tests under a new simulator project, plus operator and end-to-end documentation. It uses an MQTT client library but does not change Pico firmware, Quarkus ingestion, `/ws/seats`, the dashboard contract, broker topics, or production sensor deployment.

This change depends on the final MQTT contract and scheduler decisions in the still-active `harden-admin-sensor-lifecycle` change. Implementation must treat those artifacts and their completed firmware/backend behavior as the source of truth, avoid editing that change, and re-run simulator contract tests if it is revised or synchronized before this change is applied. The simulator complements its unfinished real-hardware acceptance task; it can complete software end-to-end acceptance but cannot close hardware-specific evidence.
