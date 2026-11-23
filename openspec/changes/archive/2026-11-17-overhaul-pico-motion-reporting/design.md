# Design

## Context

See proposal.md for motivation and the two delta specs for observable behavior. Firmware currently combines startup, networking, sensing, and publication in main.cpp. Startup exits on Wi-Fi failure, MQTT acceptance can wait indefinitely, callbacks only clear a connection flag, and publication acknowledgment failures trigger a watchdog reset. A 500 ms loop publishes edges only, with retain enabled. The CMake target uses the lwIP threadsafe background integration, so implementation must preserve that model and its locking requirements.

SensorService deserializes SensorMessage.status and forwards false values to SeatRepository. The repository also reads the DTO status directly, so renaming only the incoming field would be insufficient. Existing lifecycle tests exercise the repository; MQTT is disabled in the test configuration. The main specs already require refreshes and connection recovery; this change implements those guarantees and deliberately replaces the status/no-motion contract.

## Goals / Non-Goals

**Goals:** Separate connection control from publication scheduling; retain a single owner for connection attempts and resource cleanup; make current connected readings the only source of new observations.

**Non-Goals:** Offline sensing records, durable queues, retrospective history, connection status UI, sensor hardware changes, and changes to seat timeout semantics. No remote provisioning or new external dependencies are required.

## Decisions

### 1. Motion-only wire contract and explicit domain translation

Use `{"id":"1","motion":true}` on the existing topic. Validate required field presence and types before calling the lifecycle; reject false, null, legacy status payloads, and invalid identifiers without interrupting subsequent ingestion. Reject messages that mix the legacy status field with the new field. Translate accepted motion into the repository's existing occupied representation (`status=false`) at an explicit boundary, preferably by accepting a seat identifier for sensor occupancy rather than passing a wire DTO into repository state changes. Keep public seat DTOs and stored booleans unchanged.

Alternative: accept both formats indefinitely. A coordinated rollout is simpler and avoids retaining inverted wire semantics; compatibility with old firmware is intentionally broken.

### 2. Connection controller with deadlines

Use explicit WIFI_CONNECTING, MQTT_CONNECTING, ONLINE, and RETRY_WAIT states, with deadlines and a record of the layer being retried. Callbacks report outcomes; the main controller schedules attempts. Reuse or clean up the MQTT client deliberately rather than allocating a new client on each retry. Wi-Fi loss invalidates the MQTT session; MQTT-only failure does not force a Wi-Fi reconnect.

Proposed tunable defaults are a 30 second Wi-Fi attempt deadline, 15 second MQTT acceptance deadline, and retry delays of 1, 2, 4, 8, 16, then 30 seconds with small bounded jitter. Reset the relevant backoff after a successful connection. Ensure only one connection attempt is active and ignore stale callbacks from a discarded session. Routine connectivity/publish errors must not use the watchdog reset path. Callbacks and lwIP access must follow the existing background integration's threading rules.

Alternative: reboot on failure. This loses diagnostic context and does not provide controlled recovery during extended outages.

### 3. Connected-only scheduler without offline records

Do not collect or store sensor transitions while disconnected. On entering ONLINE, read GPIO 18 and immediately publish if high. While online, poll at the existing 500 ms cadence, publish on a rising edge, and refresh active motion on a configurable timer (proposed default: 5 seconds). Deployment must keep this interval comfortably below the backend's configured inactivity duration. A falling edge produces a local diagnostic only.

Keep only online edge/timer state and bounded in-flight publication bookkeeping. Clear these on connection loss. Never retain failed payloads for retry: subsequent publication attempts sample current input. A message already in transit can have an ambiguous outcome; duplicate delivery remains safe through existing lifecycle invariants. Do not reconstruct observations across sessions.

Alternative: store and replay offline events. Excluded by the user's decision and unnecessary for the live availability goal.

### 4. Non-retained MQTT delivery

Keep QoS 1 for broker acknowledgment, set retain=false, and disable cross-session application replay. Consume incoming MQTT metadata so the backend can reject retained observations with no proven freshness; adapt the reactive messaging method to its supported message envelope rather than relying only on byte[]. Use explicit acknowledgment handling consistent with the connector so invalid data cannot stop the channel. Clear the old retained topic value during deployment. No timestamp protocol or offline queue is added.

Alternative: retain motion=true. A later subscription could treat old motion as current; a shared topic also retains only one device's last payload.

### 5. Serial diagnostics with useful levels

Centralize firmware output with monotonic uptime, INFO/WARN/ERROR/DEBUG, and WIFI/MQTT/SENSOR/SYSTEM components. Log startup, connection outcomes, retry delay and reason, connected sensor transitions, immediate publication queueing, broker acknowledgments, and failures. Mark periodic refresh successes as DEBUG, failures as visible warnings/errors. Correlate asynchronous outcomes with an online publication context whose lifetime survives callbacks; discard stale session outcomes safely. Never claim that broker acknowledgment confirms backend ingestion. Do not print credentials or full secret-bearing configuration.

Alternative: log every loop iteration or every refresh at INFO. This hides meaningful failures in repetitive output.

## Risks / Trade-offs

- Contract cutover interrupts observations from old firmware -> coordinate backend/device rollout and keep rollback builds.
- Offline motion is deliberately lost and seats can expire during outages -> preserve existing inactivity behavior and document this accepted limitation.
- A refresh interval exceeding a deployment's inactivity duration causes false expiration -> document and verify timing against the actual deployment configuration.
- Hardware and callback timing cannot be proven by backend tests -> require broker and Wi-Fi outage checks on a physical Pico.
- In-flight QoS 1 delivery can be ambiguous -> preserve duplicate tolerance; no claim of exactly-once processing or perfect cancellation.

## Migration Plan

1. Build and test the backend and firmware together; prepare the previous compatible versions for rollback.
2. Pause old devices, clear the broker's retained pico-data message, deploy the new backend, then flash/restart devices with the new firmware. Do not log broker credentials in operating commands or instructions.
3. Confirm readable payloads, continuous-motion refresh, inactivity release, console output, and Wi-Fi/broker outage recovery.
4. Roll back firmware and backend together if necessary, keeping retained occupancy cleared. Do not replay observations from the maintenance window.
