# Design

## Context

See `proposal.md` for motivation and the three delta specs for observable behavior. The active `harden-admin-sensor-lifecycle` change already defines and mostly implements the final contract: one non-retained QoS 1 `pico-data` topic; strict motion and heartbeat envelopes; optional exact flat-motion compatibility; a five-second motion refresh; a ten-second liveness interval; acknowledgment-driven heartbeat suppression; one in-flight publication; session-gated callbacks; current-state publication on reconnect; and no offline replay. Its only unfinished task is physical Pico/broker acceptance.

The Quarkus application is Java 21 and already consumes this MQTT contract, publishes additive sensor-health fields through the existing `/ws/seats` array, and leaves occupancy/history independent from heartbeat and health transitions. The repository has no general-purpose terminal simulator or root multi-module build. The simulator must be independently runnable and testable without the Pico SDK, firmware toolchain, Quarkus process, or hardware, while its integration and manual acceptance modes use a real MQTT broker.

## Goals / Non-Goals

**Goals:**

- Make the firmware scheduling rules an explicit deterministic host-side state machine with the MQTT client behind a narrow adapter.
- Ship one portable executable JAR and documented launch commands that behave consistently on Windows, Linux, and macOS.
- Make every publication attributable to a simulator run and MQTT session without persisting traffic for later delivery.
- Support both human-driven exploration and repeatable timed scenarios using the same command and state-machine paths.
- Produce evidence that can demonstrate MQTT and application behavior while making the boundary between broker acknowledgment and backend processing unmistakable.

**Non-Goals:**

- Sharing source code with the C++ firmware or changing firmware, backend, WebSocket, dashboard, or broker configuration contracts.
- Emulating Wi-Fi association, radio loss characteristics, GPIO electrical behavior, USB serial, power cycles, Pico timing jitter, or lwIP callback ordering.
- Operating as a production sensor, a load-testing fleet, a broker proxy, or a replacement backend.
- Adding multi-seat multiplexing to one simulator instance; mixed rollout uses separately configured processes.
- Inferring backend acceptance from PUBACK. Backend and dashboard acceptance is observed separately in the manual end-to-end procedure.

## Decisions

### 1. Build a standalone Java 21 Maven application

Create `project/pico-terminal-simulator` as an independent Maven project with its own wrapper, source tree, tests, and shaded executable JAR. Use picocli for consistent command parsing and environment fallback and Eclipse Paho's asynchronous MQTT 3.1.1 client for broker interoperability. Keep the application independent from Quarkus classes so it cannot bypass MQTT ingestion or accidentally reuse backend internals.

Java 21 matches the existing backend toolchain and one JAR runs on all three target operating systems. A Quarkus command mode was rejected because it would pull the backend runtime into a small acceptance tool. C++ was rejected because it would complicate portable packaging and risk coupling to Pico headers. Python was rejected because interpreter and dependency environments vary more across acceptance machines.

The command accepts `--broker-host`, `--broker-port`, `--username`, `--password`, `--seat-id`, `--motion-refresh`, `--liveness`, `--legacy`, `--debug`, `--scenario`, and `--evidence`. Matching environment variables use a single `SMARTSEAT_SIM_` prefix. CLI values override environment values, and validation occurs before MQTT client creation. Durations use ISO-8601 values such as `PT5S` and `PT10S` so environment and CLI parsing are unambiguous. Documentation recommends the password environment variable instead of a command-line password because command lines can be retained by shells or exposed by process inspection.

### 2. Serialize all behavior through a deterministic event-loop state machine

Use one controller event loop for terminal commands, scenario actions, timer deadlines, MQTT callbacks, and shutdown. Production time is supplied by a monotonic clock plus a scheduled executor; tests inject a manual monotonic clock and deterministic scheduler. MQTT callbacks post immutable events to the loop rather than mutating controller state on library threads.

Controller state contains the current motion value, operator connection intent, connection phase, session generation, next motion-refresh deadline, next liveness deadline, retry deadline, and at most one in-flight publication `{session, kind, purpose}`. A successful connection increments the session generation, clears old deadlines, samples the current simulated state, and attempts the reconnect publication required by the active protocol mode. Every timer and callback carries the generation it belongs to, so stale work is ignored.

Envelope mode follows the final firmware ordering:

1. a motion-on transition is immediately eligible for motion;
2. while motion is on, the five-second refresh remains eligible independently of liveness;
3. when refresh and liveness are both due, motion is selected once;
4. local queue acceptance records an in-flight attempt but does not advance liveness;
5. PUBACK for the current in-flight publication sets the next liveness deadline to acknowledgment time plus the configured interval;
6. when liveness is due and no motion publication wins, current motion is sent if active and heartbeat otherwise;
7. motion-off changes only current state and never publishes a false observation.

Legacy mode uses the same motion transition and refresh logic but has no heartbeat or liveness publication path. A separate timing implementation for legacy mode was rejected because it would make mixed-rollout comparisons less trustworthy.

### 3. Treat each MQTT connection as a disposable, non-replayable session

Create a fresh asynchronous client with memory-only persistence, clean session, no disconnected-message buffer, automatic reconnect disabled, maximum in-flight publication count one, and a run/session-specific client identifier. The simulator owns reconnect attempts using the firmware's bounded exponential recovery shape (one-second initial delay capped at thirty seconds). An unexpected connection loss invalidates the session and starts recovery; `disconnect` invalidates it but suppresses recovery until `reconnect`.

Returning a delivery token without exception is logged as local queue acceptance. QoS 1 delivery completion for the current token is logged as broker PUBACK and is the only event that satisfies liveness. Queue rejection remains current-session failure and schedules a fresh current-state opportunity without preserving the payload. A delivery failure or connection loss invalidates the attempt; a later session constructs a new payload from current motion. Closing and discarding the old client, using a clean new client identity, and rejecting old-generation callbacks prevents the MQTT library from replaying an in-flight QoS 1 packet after reconnect.

Paho automatic reconnect was rejected because its reconnect and in-flight recovery behavior would obscure the no-replay guarantee. Disk-backed persistence and offline buffering are explicitly disabled for the same reason.

### 4. Keep the wire contract closed and generated from typed publication kinds

The MQTT adapter exposes no topic, QoS, or retain parameters to CLI or scenario input. A payload formatter accepts only seat id plus `MOTION` or `HEARTBEAT` in envelope mode, and only `MOTION` in legacy mode. It emits the exact compact UTF-8 JSON strings from the specification. Contract tests compare the complete bytes and metadata, not parsed subsets.

This prevents the simulator from becoming a generic publisher that could silently introduce a second topic, alternate protocol, extra JSON fields, retained state, or different QoS. Reusing backend DTO serialization was rejected because the simulator must test the external contract independently and exact property order/shape is part of the requested evidence.

### 5. Reuse one command model for interactive and scripted scenarios

The terminal parser maps `motion on`, `motion off`, `disconnect`, `reconnect`, `status`, and `quit` to controller commands. A line-oriented scenario format uses the same commands plus relative `wait <duration>` and bounded `await <condition> <timeout>` steps. Built-in named scenario files cover idle, continuous motion, shared deadline, motion ending between deadlines, delayed reconnect, active/inactive reconnect, and successive sessions. They use symbolic configured intervals where an exact deadline relationship matters rather than duplicating default milliseconds.

Broker-outage recovery is represented by an integration scenario whose harness stops and restarts the local broker while the simulator keeps running; against an external broker, the documented equivalent includes an explicit operator action and bounded awaits. Mixed rollout is a documented two-process scenario using distinct seat ids and one envelope/one legacy process. Bash and PowerShell examples launch the same JAR and scenario inputs rather than implementing protocol behavior in scripts.

An embedded multi-sensor orchestrator was rejected because it would violate the one-sensor process model and create session behavior unlike deployed devices. A scenario-only fake broker was rejected because broker integration must exercise actual MQTT QoS 1 behavior.

### 6. Separate human logs from sanitized NDJSON evidence

Human output uses stable fields for wall-clock time, monotonic elapsed time, run id, session, level, component, event, message kind, and result. INFO prints startup/config summary with secrets redacted, operator state changes, connection/reconnect changes, and failures. Routine successful refreshes, heartbeats, deadline calculations, queue acceptance, and PUBACK are DEBUG unless needed to explain a state transition.

When `--evidence` is supplied, write newline-delimited JSON with a schema version and sanitized event records. Records may contain run/session ids, timestamps, seat id, mode, event, publication purpose, exact non-secret payload, topic, QoS, retain, and result. They never contain username, password, URI user-info, raw exception configuration objects, environment dumps, or command-line echoes. Evidence creation failure is reported without exposing configuration and does not silently overwrite an existing file unless the operator explicitly chooses a new destination.

No log or trace event uses words such as "backend accepted" for PUBACK. The end-to-end guide records backend/dashboard observations as separate evidence steps.

### 7. Test the controller in layers and reserve wall-clock timing for broker integration

Unit tests drive the controller with the manual clock, fake scheduler, fake MQTT adapter, and captured diagnostics. They cover all priority, acknowledgment, reconnect, legacy, session-gating, and no-replay cases without sleeps. Contract tests verify complete UTF-8 JSON, seat id, `pico-data`, QoS 1, and `retain=false`. Configuration table tests cover CLI/environment precedence, missing and invalid values, and secret redaction from every diagnostic/evidence path.

Failsafe integration tests use a real locally startable Mosquitto broker by default and can instead use explicitly configured external broker host/port/credentials. A test subscriber verifies topic, payload bytes, QoS, and retain metadata. The local-broker test controls outage/restart and observes reconnect with current state only. Credentials are injected at runtime and excluded from reports. Unit tests remain runnable without Docker or network; integration tests are separately selected and clearly skipped with a reason when neither local container support nor an external broker is available.

The manual end-to-end procedure starts the existing backend and dashboard, runs simulator scenarios through the same broker, and records `ONLINE -> STALE -> OFFLINE -> ONLINE`, occupied motion refresh, inactivity release, and unchanged occupancy/history during heartbeat-only health updates. The procedure captures baselines before the run so it can distinguish new occupancy history from health-only traffic. A CI matrix runs the simulator unit/contract suite on Windows, Linux, and macOS; no test requires the Pico SDK.

### 8. Treat `harden-admin-sensor-lifecycle` as an upstream contract, not an edit target

Do not modify that change or mark its physical task complete. Before simulator implementation, re-read its proposal, design, four deltas, tasks, final firmware controller/tests, and backend parser/health configuration. If the upstream artifacts change, update simulator fixtures and rerun contract tests before implementation acceptance. Once the upstream change is archived or synchronized, validate this change again against the updated main specs; its new `sensor-simulation` requirements and additive acceptance/deployment requirements remain separate.

The backend must support envelopes before envelope-mode end-to-end runs. For a mixed rollout, the backend must have exact flat compatibility enabled; with compatibility disabled, the legacy process is expected to be rejected. No firmware or backend changes are needed for the simulator itself, so rollback consists of stopping/removing the tool and its documentation rather than changing production traffic handling.

## Risks / Trade-offs

- [MQTT library behavior could retransmit an unresolved QoS 1 packet] -> Disable persistence, offline buffering, and automatic reconnect; dispose the old client; use a clean new client id per session; and integration-test broker restart with an unresolved publication.
- [Wall-clock tests become flaky] -> Keep scheduler semantics under manual-clock unit tests and use generous bounded awaits only at the real-broker boundary.
- [A CLI password leaks through shell history or process inspection] -> Support the required argument but document environment injection as the normal credential path, redact parser errors and config summaries, and test that secrets never enter outputs or reports.
- [Simulator timing drifts from later firmware changes] -> Maintain exact contract fixtures, cite the upstream change in documentation, and require parity review/tests whenever `harden-admin-sensor-lifecycle` or device timing defaults change.
- [PUBACK is mistaken for application success] -> Use explicit `queued`, `broker_puback`, and separate manual `backend_observed` evidence vocabulary; never infer the latter automatically.
- [Mixed rollout scripts leave processes running] -> Give scenarios bounded durations and graceful shutdown, use distinct run/session ids, and document cleanup for both shells.
- [A real broker integration test exposes external credentials] -> Prefer an anonymous local test broker, accept external secrets only from environment, and scrub test names, exceptions, reports, and trace output.
- [Simulator success is overclaimed as hardware validation] -> Keep the hardware exclusions in specs, README, scenario reports, and the optional physical checklist, and leave the upstream hardware task independent.

## Migration Plan

1. Confirm the final `harden-admin-sensor-lifecycle` artifacts and implementation still match the payloads, defaults, acknowledgment semantics, reconnect rules, and compatibility behavior used here.
2. Add and package the standalone simulator without changing firmware, backend, WebSocket, or dashboard code; run deterministic tests on all target operating systems.
3. Run the real-broker integration suite, including broker restart and unresolved in-flight publication, using sanitized evidence.
4. Run the documented backend/dashboard end-to-end flow first in envelope mode, then in mixed mode while flat compatibility is enabled, and record software acceptance separately from optional hardware acceptance.
5. Publish only the simulator artifact and documentation. No production service deployment or data migration is required.

Rollback is to stop simulator processes and remove their local artifact/evidence files. Because the simulator introduces no server route, topic, database state, or production configuration, production rollback is unnecessary; any failed end-to-end run leaves existing backend lifecycle rules authoritative.
