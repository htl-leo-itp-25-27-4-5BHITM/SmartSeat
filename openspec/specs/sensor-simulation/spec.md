# Sensor Simulation Specification

## Purpose

Defines a repeatable cross-platform terminal simulation of one SmartSeat Pico that exercises the production MQTT, backend, realtime, and dashboard path without requiring physical sensor hardware.

## Requirements

### Requirement: Cross-platform single-sensor configuration
The simulator SHALL run as a terminal program on Windows, Linux, and macOS and SHALL represent exactly one configured sensor and seat identifier per process. Broker host, broker port, optional username and password, seat identifier, motion-refresh interval, and liveness interval SHALL be configurable by command-line arguments or environment variables, with command-line values taking precedence over environment values. Defaults SHALL match the deployed firmware contract: port `1883`, a five-second motion-refresh interval, and a ten-second liveness interval. The seat identifier SHALL be a positive integer encoded as a string in published JSON.

#### Scenario: Command-line configuration overrides environment
- **WHEN** an option is supplied both by environment variable and command-line argument
- **THEN** the simulator uses the command-line value for that option and still represents only the configured seat

#### Scenario: Optional broker credentials are absent
- **WHEN** the configured broker accepts an anonymous connection and no username or password is supplied
- **THEN** the simulator connects without inventing credentials

#### Scenario: Configuration is missing or invalid
- **WHEN** a required value is absent or the port, seat identifier, refresh interval, or liveness interval is invalid
- **THEN** the simulator exits or remains unstarted with a clear validation error before publishing any message and without revealing a supplied secret

### Requirement: Exact MQTT publication contract
In envelope mode the simulator SHALL publish only on topic `pico-data`, with QoS 1 and `retain=false`, using exactly `{"messageType":"motion","data":{"id":"<seat-id>","motion":true}}` for motion and exactly `{"messageType":"heartbeat","data":{"id":"<seat-id>"}}` for heartbeat. It SHALL NOT publish a no-motion observation, use a second topic, call a new backend endpoint, or use an alternative transport. Topic, QoS, and retain behavior SHALL NOT be user-overridable.

#### Scenario: Motion publication
- **WHEN** simulated motion starts or a current-motion refresh is due while connected in envelope mode
- **THEN** the simulator queues the exact motion envelope on `pico-data` with QoS 1 and `retain=false`

#### Scenario: Heartbeat publication
- **WHEN** a heartbeat is due while connected and no motion publication takes priority
- **THEN** the simulator queues the exact heartbeat envelope on `pico-data` with QoS 1 and `retain=false`

#### Scenario: Motion turns off
- **WHEN** the simulated state changes from motion on to motion off
- **THEN** the simulator publishes no false-valued or other no-motion payload

### Requirement: Explicit legacy simulation mode
The simulator SHALL offer an explicit legacy mode that publishes only the exact flat motion payload `{"id":"<seat-id>","motion":true}` on `pico-data` with QoS 1 and `retain=false`. Legacy mode SHALL preserve motion-on and active-motion refresh behavior but SHALL NOT publish heartbeat, no-motion, envelope, or invented legacy-liveness messages. Mixed rollout SHALL be represented by separate single-sensor processes in envelope and legacy modes.

#### Scenario: Legacy motion is active
- **WHEN** motion begins or refreshes in explicit legacy mode
- **THEN** the simulator queues the exact flat motion payload and no envelope

#### Scenario: Legacy sensor is idle or reconnects inactive
- **WHEN** a legacy-mode process is idle or reconnects while motion is inactive
- **THEN** it publishes no heartbeat or substitute liveness message

#### Scenario: Mixed rollout
- **WHEN** one legacy-mode process and one envelope-mode process use distinct configured seat identifiers against the same broker and backend
- **THEN** each process emits only its selected contract on the single `pico-data` topic

### Requirement: Broker-acknowledged liveness scheduling
In envelope mode the simulator SHALL reproduce the firmware scheduler using broker acknowledgment rather than local queue acceptance as publication success. Only a broker-confirmed supported publication SHALL establish the next liveness deadline. An acknowledged motion publication SHALL satisfy the liveness interval, and a heartbeat SHALL be sent only when no acknowledged motion publication has satisfied that interval. Active motion SHALL continue at the configured motion-refresh cadence. When motion and liveness are due together, the simulator SHALL publish motion and suppress the redundant heartbeat. The simulator SHALL keep at most one publication in flight per session.

#### Scenario: Queue acceptance without acknowledgment
- **WHEN** the MQTT client accepts a publication locally but no PUBACK is received
- **THEN** the simulator records queueing but does not advance the liveness deadline or report successful publication

#### Scenario: Acknowledged motion suppresses heartbeat
- **WHEN** a motion publication receives PUBACK within the current liveness interval
- **THEN** that acknowledgment establishes the next liveness deadline and no heartbeat is sent for the satisfied interval

#### Scenario: Shared motion and heartbeat deadline
- **WHEN** an active-motion refresh and liveness become due at the same instant
- **THEN** exactly the current motion publication is attempted and no heartbeat is queued for that instant

#### Scenario: Motion ends between deadlines
- **WHEN** motion becomes inactive after an acknowledged motion and before the next liveness deadline
- **THEN** no no-motion message is sent and an envelope-mode heartbeat becomes eligible at the liveness deadline

#### Scenario: Publication fails or remains unconfirmed
- **WHEN** a publication is rejected, fails acknowledgment, or loses its session before acknowledgment
- **THEN** it does not satisfy liveness and is never stored for later replay

### Requirement: Session recovery without offline replay
While disconnected, the simulator SHALL publish and buffer no sensor messages. Each successful MQTT connection SHALL start a new simulator session and invalidate pending work and callbacks from older sessions. On reconnect, envelope mode SHALL immediately attempt current motion when motion is active and otherwise immediately attempt a heartbeat; legacy mode SHALL immediately attempt current motion only when active. Recovery after an unexpected broker or network loss SHALL retry connection with bounded backoff, while the `disconnect` command SHALL keep the process intentionally offline until `reconnect`. Reconnection SHALL publish only current simulated state and SHALL NOT replay missed, failed, queued, or unacknowledged messages from an earlier session.

#### Scenario: Motion occurs entirely while disconnected
- **WHEN** motion turns on and off during a disconnected period and is inactive at reconnection
- **THEN** envelope mode attempts one current heartbeat and sends no representation of the offline motion

#### Scenario: Reconnect with active motion
- **WHEN** a process reconnects while its current simulated state is motion on
- **THEN** it immediately attempts a fresh current motion publication and resumes refresh scheduling from the new session

#### Scenario: Reconnect with inactive motion
- **WHEN** an envelope-mode process reconnects while its current simulated state is motion off
- **THEN** it immediately attempts a fresh heartbeat and resumes liveness scheduling from the new session

#### Scenario: Broker outage and recovery
- **WHEN** the broker becomes unavailable and later returns without an intentional disconnect
- **THEN** the simulator reports the lost session, reconnects with bounded retry delay, and sends only the state current at the recovered connection

#### Scenario: Successive sessions
- **WHEN** a process disconnects and reconnects multiple times with publications unresolved in earlier sessions
- **THEN** no earlier-session callback changes the current deadline and no earlier publication is replayed

### Requirement: Interactive and scriptable operation
Interactive mode SHALL support at least `motion on`, `motion off`, `disconnect`, `reconnect`, `status`, and `quit`. The same state-changing commands and timed waits SHALL be consumable from a non-interactive scenario input so runs are reproducible. The distributed scenario catalog and documentation SHALL cover idle heartbeat cadence, continuous motion, a shared motion/liveness deadline, motion ending between deadlines, intentional loss with delayed reconnect, broker outage and recovery, reconnect with active and inactive motion, mixed legacy/envelope rollout, and multiple successive sessions without offline replay.

#### Scenario: Interactive state control
- **WHEN** an operator enters a supported interactive command
- **THEN** the simulator applies it to the single simulated sensor and reports the resulting state or command error without restarting the process

#### Scenario: Deterministic scenario input
- **WHEN** a scenario is executed with the same initial configuration and scripted timing
- **THEN** the simulator applies the same ordered state transitions and produces equivalent protocol events apart from run identifiers and absolute timestamps

#### Scenario: Unknown command
- **WHEN** interactive or scripted input contains an unsupported command or invalid arguments
- **THEN** the simulator rejects that command with usage guidance without publishing an unintended message

### Requirement: Secret-safe diagnostics and evidence
Terminal diagnostics SHALL identify time, simulator session, connection and reconnect events, simulated motion transitions, message type, local queue acceptance, PUBACK, and failures in understandable structured output. Normal verbosity SHALL keep routine successful refreshes and heartbeats quiet, while debug verbosity SHALL expose the complete timing sequence. Diagnostics SHALL describe PUBACK only as broker acknowledgment and SHALL NOT claim backend processing. Passwords and other reusable credentials SHALL never appear in console output, errors, evidence files, or test artifacts. When requested, the simulator SHALL write a sanitized machine-readable trace suitable for acceptance evidence without secret-bearing connection data.

#### Scenario: Normal successful operation
- **WHEN** the simulator runs at normal verbosity through routine refresh and heartbeat cycles
- **THEN** connection changes, state changes, and failures remain visible while routine successful cycles do not flood the terminal

#### Scenario: Debug timing inspection
- **WHEN** debug mode is enabled
- **THEN** queueing, PUBACK, deadlines, priorities, session changes, and reconnect timing are emitted without credentials and without equating PUBACK with backend processing

#### Scenario: Evidence trace is requested
- **WHEN** an operator supplies an evidence output destination
- **THEN** the simulator writes parseable sanitized events containing the protocol and timing evidence needed for acceptance but no username, password, or reusable secret

### Requirement: Software acceptance boundary
The simulator SHALL exercise the real MQTT broker and the existing Quarkus ingestion, `/ws/seats`, and dashboard path without changing those interfaces. Simulator evidence MAY be used to accept MQTT contract, backend ingestion, sensor health, occupancy, history independence, realtime recovery, and dashboard behavior. It SHALL NOT be presented as evidence for Pico radio behavior, GPIO sensing, USB serial output, electrical power behavior, or real Pico SDK and lwIP callbacks; those checks SHALL remain in a separately documented optional hardware acceptance procedure.

#### Scenario: Simulator-driven end-to-end acceptance
- **WHEN** a simulator scenario is run through a real broker, the existing backend, `/ws/seats`, and the existing dashboard
- **THEN** the resulting evidence can verify software-visible `ONLINE`, `STALE`, `OFFLINE`, recovery, occupancy, and history behavior without another protocol path

#### Scenario: Hardware claim is evaluated
- **WHEN** an acceptance report contains only simulator and host-test evidence
- **THEN** it explicitly leaves radio, GPIO, USB serial, power, and real SDK/lwIP behavior unverified
