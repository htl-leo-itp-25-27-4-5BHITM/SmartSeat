# Tasks

## 1. Backend motion contract

- [x] 1.1 Replace SensorMessage.status ingestion with strict id/motion validation and explicit occupied-state translation into SeatRepository; verify tests accept positive numeric/string ids and motion=true, reject missing/null/false/string motion, invalid ids, malformed JSON, legacy/mixed status fields, and unknown seats without mutation.
- [x] 1.2 Adapt MQTT ingestion to inspect retained metadata and handle invalid observations without stopping consumption; verify a retained observation is rejected and an invalid message followed by valid motion still processes successfully.
- [x] 1.3 Update repository callers and lifecycle tests for the motion contract; verify repeated motion refreshes the timer without replacing interval start, duplicate delivery produces one interval, and no further motion results in existing inactivity release. Run the backend test suite.

## 2. Firmware recovery and publication

- [x] 2.1 Introduce connection states, attempt deadlines, capped backoff, and explicit MQTT client ownership using the existing background lwIP integration; verify the firmware builds for pico2_w and controlled Wi-Fi/MQTT failures do not exit, spin indefinitely inside an acceptance wait, allocate clients repeatedly, or reboot routinely.
- [x] 2.2 Replace edge-based status publication with non-retained motion=true observations on connected rising edges and periodic active refreshes; add tunable refresh/retry/log settings and verify a broker trace shows no falling-edge messages, correct payloads, and refreshes below the chosen backend timeout.
- [x] 2.3 Clear online scheduling and session state on disconnection and sample current input on reconnection; verify active input publishes immediately after reconnect, inactive input publishes nothing, and a complete motion pulse during an outage is never replayed. Confirm failed payloads are not retained for later retry.
- [x] 2.4 Handle publication queue errors, acknowledgment failures, and stale session callbacks without routine watchdog resets or dangling callback context; verify failures are observable and later attempts read the current sensor input without an offline backlog.

## 3. Console diagnostics

- [x] 3.1 Add centralized uptime/severity/component logging for startup, connections, retry reasons/delays, connected sensor transitions, and publication outcomes; verify serial captures distinguish queued messages from broker acknowledgments and contain no reusable secrets.
- [x] 3.2 Put successful periodic refresh details at DEBUG while keeping connection changes and errors visible at normal verbosity; verify a continuous-motion serial capture stays readable and debug mode exposes refresh details.

## 4. Integration and operating guide

- [x] 4.1 Document configuration, the motion payload, refresh-versus-timeout constraint, coordinated rollout/rollback, clearing legacy retained pico-data, and the intentional loss of offline observations; verify instructions match the implemented settings and builds.
- [x] 4.2 Build the firmware and run backend tests, then verify the integrated device starts occupancy, refreshes continuous motion without duplicate intervals, sends no no-motion message, and allows inactivity release after motion ends; record results and any hardware availability limitation.
- [x] 4.3 Exercise physical Pico startup without Wi-Fi, startup without a broker, runtime Wi-Fi loss, broker restart, repeated recovery, publication failure, and offline-only motion; verify bounded retries, no routine power cycle, current-reading-only recovery, no offline replay, and useful console output. Confirm backend resubscription cannot resurrect retained occupancy.

## Verification scope (2026-10-19, historical)

Tasks 2.1, 2.3 and 2.4 are verified at the controller level by executing the actual
firmware source with SDK boundary doubles. The pico2_w SDK build also passes.
Physical Wi-Fi/broker interruption and SDK callback timing remain explicitly part
of task 4.3; they are not claimed as tested. See verification.md for evidence.

Remaining tasks 2.2, 3.1, 3.2, 4.2 and 4.3 have their implementation in place.
Host tests cover their software behavior, but the specified broker trace, full
serial captures at both verbosity levels, integrated physical occupancy lifecycle
and physical outage evidence are still missing. Shared infrastructure cannot be
interrupted by the user, so those acceptance checks remain open.

## Acceptance completion (2026-11-17)

The user confirmed that the remaining acceptance tests are done. Tasks 2.2,
3.1, 3.2, 4.2 and 4.3 are now checked off based on that confirmation. All 12 tasks
are complete. The limitations above describe the earlier verification session;
see verification.md for the completion record.
