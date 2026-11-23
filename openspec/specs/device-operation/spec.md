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
Each device SHALL be configured with one seat identifier and SHALL publish `{"id":"<seat-id>","motion":true}` on `pico-data` when motion begins while connected. Observations SHALL be non-retained. The device SHALL NOT publish a no-motion observation.

#### Scenario: Motion begins
- **WHEN** the connected device's input changes from no motion to motion detected
- **THEN** it immediately attempts to publish the configured seat identifier with `motion=true`

#### Scenario: Motion ends
- **WHEN** the sensor changes from motion detected to no motion
- **THEN** the device sends no observation and leaves seat release to backend inactivity rules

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
