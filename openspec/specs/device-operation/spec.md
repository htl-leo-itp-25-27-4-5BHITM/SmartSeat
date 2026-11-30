# Device Operation Specification

## Purpose

Defines how the supported Raspberry Pi Pico 2 W motion-sensor unit starts, observes a seat, publishes data, reconnects, and exposes diagnostics.

## Requirements

### Requirement: Supported baseline device
The baseline occupancy device SHALL be a Raspberry Pi Pico 2 W connected to one motion sensor whose signal output is wired to GPIO 18, with appropriate power and ground connections.

#### Scenario: Correctly wired startup
- **WHEN** the device receives stable USB power and the sensor is wired to the documented pins
- **THEN** the firmware initializes the GPIO input without requiring an interactive start command

### Requirement: Network startup
The device SHALL use externally supplied Wi-Fi and MQTT configuration, connect to the configured network, and establish an MQTT session before publishing observations. Unavailable services SHALL result in bounded connection attempts and capped retry delays rather than terminating normal operation.

#### Scenario: Network available
- **WHEN** configured Wi-Fi and MQTT services are reachable
- **THEN** the device connects and becomes ready to publish observations

#### Scenario: Network unavailable at boot
- **WHEN** Wi-Fi or MQTT is unavailable during startup
- **THEN** the device logs the failure and continues bounded reconnection attempts without crashing or requiring a power cycle

### Requirement: Seat-specific observation publication
Each device SHALL be configured with one seat identifier and SHALL publish `{"messageType":"motion","data":{"id":"<seat-id>","motion":true}}` on `pico-data` when motion begins while connected. Motion messages SHALL be non-retained. The device SHALL NOT publish a no-motion observation.

#### Scenario: Motion begins
- **WHEN** the connected device's input changes from no motion to motion detected
- **THEN** it immediately attempts to publish the configured seat identifier in a `motion` envelope with `motion=true`

#### Scenario: Motion ends
- **WHEN** the sensor changes from motion detected to no motion
- **THEN** the device sends no motion observation and leaves seat release to backend inactivity rules while fallback heartbeats remain eligible

### Requirement: Continued occupancy refresh
While connected and motion remains detected, the device SHALL publish periodic current motion observations at a configured interval shorter than the deployed backend inactivity duration. These observations SHALL refresh occupancy without creating another interval.

#### Scenario: Continuous motion state
- **WHEN** motion remains detected longer than the configured inactivity duration with connectivity available
- **THEN** periodic valid observations prevent expiration solely because no edge transition occurred

#### Scenario: No motion between refreshes
- **WHEN** the current input is no motion at a scheduled refresh
- **THEN** no observation is sent

### Requirement: Connection recovery
The device SHALL recover from temporary Wi-Fi or MQTT loss without a power cycle under normal recoverable conditions. It SHALL retry with capped backoff, restore Wi-Fi before MQTT when necessary, and inspect the current sensor input after reconnecting. It SHALL NOT record, buffer, or replay offline sensor observations.

#### Scenario: MQTT connection drops
- **WHEN** an established MQTT connection is lost while Wi-Fi remains available
- **THEN** publication stops, MQTT reconnect attempts use capped backoff, and normal operation resumes after connection succeeds

#### Scenario: Wi-Fi connection drops
- **WHEN** Wi-Fi is lost
- **THEN** publication stops and the device restores Wi-Fi before establishing a new MQTT session

#### Scenario: Reconnect with active motion
- **WHEN** MQTT reconnects and the current sensor input indicates motion
- **THEN** the device immediately attempts a fresh motion observation and resumes periodic refreshes

#### Scenario: Motion occurred only during an outage
- **WHEN** motion starts and ends while disconnected and no motion is present on reconnection
- **THEN** no observation representing that offline motion is sent

#### Scenario: Publication fails
- **WHEN** an observation cannot be queued or its acknowledgment fails
- **THEN** the device logs the failure without a routine reboot or creating an offline backlog, and future attempts use a fresh reading while connected

### Requirement: Local diagnostics
The device SHALL expose startup, connection, retry, sensor transition, publication, and unrecoverable error events through serial output containing uptime, severity, and component. Logs SHALL exclude reusable secrets, distinguish publication queueing from broker acknowledgment, and keep periodic refresh details at debug level. Broker acknowledgment SHALL NOT be described as backend processing confirmation.

#### Scenario: Inspect serial output
- **WHEN** an operator connects a serial monitor
- **THEN** logs identify operational state, connection failures, and retry delays without revealing Wi-Fi or MQTT passwords

#### Scenario: Publication outcome
- **WHEN** a publication is queued and subsequently acknowledged or fails
- **THEN** the output distinguishes queue acceptance, broker acknowledgment, and failure

#### Scenario: Quiet normal operation
- **WHEN** motion remains continuously detected at normal log verbosity
- **THEN** routine refresh details do not flood the console, while connection changes and failures remain visible

### Requirement: Prototype alternatives remain excluded
NFC, Tuya, ultrasonic, button, and infrared-barrier devices SHALL NOT be required for baseline operation unless adopted by a later approved specification change.

#### Scenario: Baseline acceptance test
- **WHEN** SmartSeat is tested against this baseline
- **THEN** the test does not require any excluded proof-of-concept sensor technology

### Requirement: Simulator and physical-device acceptance boundary
The platform-independent terminal simulator MAY substitute for a physical Pico when accepting MQTT payload, timing, reconnect, backend, sensor-health, occupancy, history, realtime, and dashboard behavior through a real broker. The Raspberry Pi Pico 2 W SHALL remain the baseline production occupancy device, and simulator results SHALL NOT replace separately documented optional hardware checks for radio connectivity, GPIO input, USB serial diagnostics, electrical power, or real Pico SDK and lwIP callback behavior.

#### Scenario: Software end-to-end behavior is accepted without a Pico
- **WHEN** the simulator drives the documented MQTT contract through a real broker and the existing application path
- **THEN** software protocol and end-to-end behavior can be accepted without the Pico SDK or physical Pico hardware

#### Scenario: Hardware-specific acceptance remains open
- **WHEN** simulator-driven software acceptance succeeds but no physical device has been exercised
- **THEN** the acceptance record does not claim that radio, GPIO, USB serial, power, or real SDK/lwIP behavior passed

### Requirement: Fallback heartbeat publication
While MQTT is connected, the device SHALL ensure that at least one supported message is successfully published within each configured liveness interval. A successful motion publication SHALL satisfy that interval; when no motion publication has done so, the device SHALL publish a non-retained heartbeat envelope. The default liveness interval SHALL be 10 seconds. Deployment documentation SHALL expose the configured interval so the backend offline threshold can be validated as at least three times that interval plus a positive safety margin.

#### Scenario: Idle connected sensor
- **WHEN** the device remains connected and publishes no motion message during a liveness interval
- **THEN** it publishes `{"messageType":"heartbeat","data":{"id":"<seat-id>"}}` on `pico-data`

#### Scenario: Motion supplies liveness
- **WHEN** a motion message is successfully published within the current liveness interval
- **THEN** no additional heartbeat is required for that interval

#### Scenario: Reconnect without motion
- **WHEN** MQTT reconnects and the current sensor input indicates no motion
- **THEN** the device immediately attempts a heartbeat and resumes liveness scheduling

#### Scenario: Heartbeat publication fails
- **WHEN** a heartbeat cannot be queued or acknowledged
- **THEN** the device logs the failure, does not retain an offline heartbeat for replay, and continues normal connection recovery and future current-message attempts

#### Scenario: Liveness interval is configured
- **WHEN** deployment overrides the default device liveness interval
- **THEN** the deployed value is documented and the backend offline threshold is validated against three liveness opportunities plus a positive safety margin
