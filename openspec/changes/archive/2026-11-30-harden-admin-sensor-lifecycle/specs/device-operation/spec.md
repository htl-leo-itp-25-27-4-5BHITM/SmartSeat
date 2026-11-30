# Spec Delta

## ADDED Requirements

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

## MODIFIED Requirements

### Requirement: Seat-specific observation publication
Each device SHALL be configured with one seat identifier and SHALL publish `{"messageType":"motion","data":{"id":"<seat-id>","motion":true}}` on `pico-data` when motion begins while connected. Motion messages SHALL be non-retained. The device SHALL NOT publish a no-motion observation.

#### Scenario: Motion begins
- **WHEN** the connected device's input changes from no motion to motion detected
- **THEN** it immediately attempts to publish the configured seat identifier in a `motion` envelope with `motion=true`

#### Scenario: Motion ends
- **WHEN** the sensor changes from motion detected to no motion
- **THEN** the device sends no motion observation and leaves seat release to backend inactivity rules while fallback heartbeats remain eligible

