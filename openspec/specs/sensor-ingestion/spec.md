# Sensor Ingestion Specification

## Purpose

Defines the MQTT observation contract and the validation and reliability rules that convert sensor messages into trustworthy seat-lifecycle input.

## Requirements

### Requirement: MQTT observation contract
The ingestion service SHALL extend its existing parser to consume strict non-retained JSON envelopes from the configured `pico-data` channel using an outer object containing exactly `messageType` and object-valued `data`. A `motion` message SHALL contain a positive seat `id` and boolean `motion` equal to `true`; a `heartbeat` message SHALL contain a positive seat `id`. A numeric identifier or a string containing only a positive integer SHALL be accepted. A valid motion message SHALL start or refresh occupancy and establish timestamped sensor liveness, while a valid heartbeat SHALL establish liveness without starting, refreshing, or releasing an occupancy interval.

An explicit deployment setting SHALL additionally allow the exact former flat motion shape containing only `id` and `motion=true`. The parser branch SHALL remain available when the setting is disabled, but disabled flat messages SHALL be rejected. The legacy `status` contract SHALL never be accepted.

#### Scenario: Occupancy observation
- **WHEN** the service receives `{"messageType":"motion","data":{"id":"1","motion":true}}` for a configured seat
- **THEN** it submits a valid occupancy observation to that seat's lifecycle and records sensor liveness

#### Scenario: Enveloped heartbeat
- **WHEN** the service receives `{"messageType":"heartbeat","data":{"id":"1"}}` for a configured seat
- **THEN** it records sensor liveness without starting, refreshing, or releasing occupancy

#### Scenario: Numeric identifier
- **WHEN** either supported message type contains numeric `id` value `1`
- **THEN** it processes the same seat mapping as for string value `"1"`

#### Scenario: No-motion observation
- **WHEN** a `motion` message contains `motion=false`
- **THEN** it rejects the message without changing liveness or occupancy

#### Scenario: Legacy flat observation
- **WHEN** compatibility is enabled and the service receives exact flat message `{"id":"1","motion":true}` for a configured seat
- **THEN** it starts or refreshes occupancy, records its reception time and legacy-use telemetry, and leaves the sensor in compatibility-mode health until an envelope is received

#### Scenario: Flat compatibility disabled
- **WHEN** compatibility is disabled and the service receives `{"id":"1","motion":true}`
- **THEN** it rejects the message without changing liveness or occupancy

#### Scenario: Legacy observation
- **WHEN** the service receives a message using the legacy `status` field
- **THEN** it rejects the message without changing liveness or occupancy

### Requirement: Payload validation
The ingestion service SHALL reject malformed JSON, envelope outer objects with missing or additional properties, unsupported message types, non-object `data`, missing or additional type-specific data fields, flat objects with missing or additional properties, invalid motion values, non-positive or non-integer identifiers, and identifiers that do not map to a configured seat. Rejection SHALL leave sensor health and seat state unchanged and SHALL NOT prevent subsequent valid messages from being processed.

#### Scenario: Malformed message
- **WHEN** a message cannot be parsed according to the supported envelope and type-specific data contract
- **THEN** no liveness or seat state changes and rejection is logged without exposing credentials or arbitrary payload contents

#### Scenario: Unknown message type
- **WHEN** an otherwise valid envelope names an unsupported `messageType`
- **THEN** no liveness or seat state changes

#### Scenario: Unknown device mapping
- **WHEN** a syntactically valid supported message references an unknown seat identifier
- **THEN** no catalog entry, sensor-health record, or seat state is created implicitly and the unknown mapping is recorded

#### Scenario: Processing continues after rejection
- **WHEN** an invalid message is followed by a valid supported message
- **THEN** the valid message is processed normally

### Requirement: Duplicate delivery tolerance
The ingestion service SHALL tolerate duplicate delivery without creating duplicate occupancy intervals or history records.

#### Scenario: Duplicate occupied message
- **WHEN** the same occupied observation is delivered more than once while the seat is occupied
- **THEN** the active interval remains singular and only the last-observed time may be refreshed

### Requirement: Retained and stale message safety
The ingestion service SHALL reject retained enveloped and flat motion or heartbeat messages because their freshness cannot be established. Supported devices SHALL publish non-retained current messages and SHALL NOT replay offline readings or heartbeats; deployment SHALL clear any legacy retained `pico-data` message before relying on current envelope traffic.

#### Scenario: Stale retained occupancy
- **WHEN** the service receives a retained motion message
- **THEN** it does not start or extend occupancy and does not establish sensor liveness

#### Scenario: Retained heartbeat
- **WHEN** the service receives a retained heartbeat
- **THEN** it does not update `lastSeenAt` or sensor health

#### Scenario: Backend resubscribes without current motion
- **WHEN** the backend resubscribes
- **THEN** no broker-retained message starts or refreshes occupancy or sensor liveness

### Requirement: Ingestion continuity
Temporary MQTT disconnection SHALL not corrupt existing seat state, and the service SHALL resume validation and processing after reconnection.

#### Scenario: Broker unavailable
- **WHEN** the MQTT broker becomes unavailable
- **THEN** the service records the connectivity failure and leaves existing seat states to their lifecycle timeout rules

#### Scenario: Broker reconnects
- **WHEN** the MQTT connection is restored
- **THEN** the service resumes consuming observations without creating duplicate intervals from redelivery
