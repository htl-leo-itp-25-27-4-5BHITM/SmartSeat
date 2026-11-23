# Sensor Ingestion Specification

## Purpose

Defines the MQTT observation contract and the validation and reliability rules that convert sensor messages into trustworthy seat-lifecycle input.

## Requirements

### Requirement: MQTT observation contract
The ingestion service SHALL consume JSON observations from the configured `pico-data` channel containing a seat `id` and boolean `motion` equal to `true`. A numeric identifier or a string containing only a positive integer SHALL be accepted. A motion observation SHALL start or refresh occupancy; inactivity rules SHALL determine release. The legacy `status` contract SHALL no longer be accepted.

#### Scenario: Occupancy observation
- **WHEN** the service receives `{"id":"1","motion":true}` for a configured seat
- **THEN** it submits a valid occupancy observation to that seat's lifecycle

#### Scenario: Numeric identifier
- **WHEN** the service receives `{"id":1,"motion":true}` for a configured seat
- **THEN** it processes the same occupancy observation as for the equivalent string identifier

#### Scenario: No-motion observation
- **WHEN** the service receives `motion=false`
- **THEN** it rejects the observation without starting, refreshing, or releasing a seat

#### Scenario: Legacy observation
- **WHEN** the service receives a message using the legacy `status` field
- **THEN** it rejects the observation without starting, refreshing, or releasing a seat

### Requirement: Payload validation
The ingestion service SHALL reject malformed JSON, missing required fields, non-boolean motion values, motion values other than `true`, non-positive identifiers, non-integer identifiers, and identifiers that do not map to a configured seat. Rejection SHALL leave seat state unchanged and SHALL NOT prevent subsequent valid messages from being processed.

#### Scenario: Malformed message
- **WHEN** a message cannot be parsed according to the motion observation contract
- **THEN** no seat state changes and rejection is logged without exposing credentials or secrets

#### Scenario: Unknown device mapping
- **WHEN** a syntactically valid observation references an unknown seat identifier
- **THEN** no catalog entry or seat state is created implicitly and the unknown mapping is recorded

#### Scenario: Processing continues after rejection
- **WHEN** an invalid observation is followed by a valid observation
- **THEN** the valid observation is processed normally

### Requirement: Duplicate delivery tolerance
The ingestion service SHALL tolerate duplicate delivery without creating duplicate occupancy intervals or history records.

#### Scenario: Duplicate occupied message
- **WHEN** the same occupied observation is delivered more than once while the seat is occupied
- **THEN** the active interval remains singular and only the last-observed time may be refreshed

### Requirement: Retained and stale message safety
The ingestion service SHALL reject retained occupancy observations whose freshness cannot be established. Supported devices SHALL publish non-retained current observations and SHALL NOT replay offline readings; deployment SHALL clear the legacy retained `pico-data` message before enabling the new contract.

#### Scenario: Stale retained occupancy
- **WHEN** the service subscribes and receives an occupied retained message that cannot be established as current
- **THEN** it does not start or extend an occupancy interval solely from that message

#### Scenario: Backend resubscribes without current motion
- **WHEN** the backend resubscribes after migration and devices have no current motion
- **THEN** no broker-retained observation starts or refreshes occupancy

### Requirement: Ingestion continuity
Temporary MQTT disconnection SHALL not corrupt existing seat state, and the service SHALL resume validation and processing after reconnection.

#### Scenario: Broker unavailable
- **WHEN** the MQTT broker becomes unavailable
- **THEN** the service records the connectivity failure and leaves existing seat states to their lifecycle timeout rules

#### Scenario: Broker reconnects
- **WHEN** the MQTT connection is restored
- **THEN** the service resumes consuming observations without creating duplicate intervals from redelivery
