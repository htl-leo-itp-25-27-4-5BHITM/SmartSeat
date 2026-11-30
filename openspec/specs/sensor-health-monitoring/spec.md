# Sensor Health Monitoring Specification

## Purpose

Defines how SmartSeat derives trustworthy sensor reachability from accepted MQTT traffic and presents health separately from seat occupancy.

## Requirements

### Requirement: Accepted messages establish liveness
The system SHALL record the backend reception time of every valid, non-retained enveloped `motion` or `heartbeat` message for a configured seat as that sensor's `lastSeenAt`. When flat-motion compatibility is enabled, an accepted flat motion message SHALL also update `lastSeenAt`, continue occupancy processing, and record legacy-use telemetry, but the sensor SHALL remain in compatibility-mode health until its first valid envelope. Malformed messages, unsupported message types, disabled flat messages, retained messages, and messages for unknown seats SHALL NOT establish liveness.

#### Scenario: Motion message supplies liveness
- **WHEN** the backend accepts a valid `motion` message for a configured seat
- **THEN** it updates both the sensor's `lastSeenAt` and the seat lifecycle according to the motion observation

#### Scenario: Heartbeat supplies liveness only
- **WHEN** the backend accepts a valid `heartbeat` message for a configured seat
- **THEN** it updates the sensor's `lastSeenAt` without starting, refreshing, or ending an occupancy interval

#### Scenario: Enabled flat motion supplies compatibility evidence
- **WHEN** compatibility is enabled and the backend accepts an exact flat motion message for a configured seat
- **THEN** it updates `lastSeenAt`, processes occupancy, records legacy use, and keeps the sensor in compatibility-mode health

#### Scenario: Invalid message supplies no liveness
- **WHEN** the backend rejects a malformed, retained, unsupported, or unmapped message
- **THEN** it preserves the previous `lastSeenAt` and sensor-health state

### Requirement: Sensor health states
The system SHALL expose each configured sensor's health as exactly one of `UNKNOWN`, `ONLINE`, `STALE`, or `OFFLINE`. While flat-motion compatibility is enabled, a sensor that has not sent a valid envelope during the current backend process SHALL be `ONLINE` regardless of message history or age. After its first valid envelope, the system SHALL derive that sensor's state from runtime `lastSeenAt` and configurable ordered age thresholds. When compatibility is disabled, a sensor without `lastSeenAt` SHALL be `UNKNOWN`. Unless deployment configuration overrides them, `ONLINE` SHALL cover an age of at most 20 seconds, `STALE` SHALL cover an age greater than 20 and at most 35 seconds, and `OFFLINE` SHALL cover an age greater than 35 seconds.

The configured offline threshold SHALL be at least three times the deployed device liveness interval plus a positive safety margin. With the default ten-second liveness interval, the default offline threshold SHALL be 35 seconds and therefore include a five-second safety margin.

#### Scenario: Compatibility-enabled sensor has not sent an envelope
- **WHEN** compatibility is enabled and a configured sensor has not sent a valid envelope during the current backend process
- **THEN** its health is `ONLINE` even if it has no accepted message history or its last flat message is older than the offline threshold

#### Scenario: First envelope enables age-based health
- **WHEN** a compatibility-mode sensor sends its first valid motion or heartbeat envelope
- **THEN** it records `lastSeenAt`, leaves compatibility-mode health, and becomes subject to the configured age thresholds

#### Scenario: Recent liveness evidence
- **WHEN** a configured sensor's most recent accepted message is no more than the online threshold old
- **THEN** its health state is `ONLINE`

#### Scenario: Delayed sensor
- **WHEN** the last accepted message is older than the online threshold but no older than the offline threshold
- **THEN** the sensor health state is `STALE`

#### Scenario: Missing sensor messages
- **WHEN** the last accepted message is older than the offline threshold
- **THEN** the sensor health state is `OFFLINE`

#### Scenario: Sensor has never reported
- **WHEN** compatibility is disabled and a configured sensor has no accepted message history
- **THEN** its health state is `UNKNOWN`

#### Scenario: Fresh message restores health
- **WHEN** a valid message is accepted for a `STALE` or `OFFLINE` sensor
- **THEN** its health immediately becomes `ONLINE`

#### Scenario: Invalid threshold relationship
- **WHEN** deployment configuration sets the offline threshold below three times the deployed liveness interval plus the positive safety margin
- **THEN** configuration validation rejects the inconsistent health timing values

### Requirement: Authoritative health timestamps
The system SHALL use a backend-controlled UTC reception timestamp for health calculations and SHALL expose `lastSeenAt` as an unambiguous ISO 8601 instant when available. This change SHALL keep `lastSeenAt` and envelope-seen state in backend runtime memory; a normal application restart SHALL reset that state. Preservation across restarts is deferred to a separate persistence change.

#### Scenario: Device clock is absent or incorrect
- **WHEN** a valid sensor message contains no trustworthy device timestamp
- **THEN** the backend reception time determines `lastSeenAt` and health

#### Scenario: Application restarts with compatibility enabled
- **WHEN** the application restarts after a sensor has established liveness and compatibility remains enabled
- **THEN** the runtime timestamp and envelope-seen marker reset and the sensor returns to compatibility-mode `ONLINE` until a new envelope arrives

#### Scenario: Application restarts with compatibility disabled
- **WHEN** the application restarts and compatibility is disabled
- **THEN** a sensor without new runtime liveness evidence is `UNKNOWN` until a valid envelope arrives

### Requirement: Realtime sensor-health delivery
The system SHALL extend the complete seat arrays delivered by the existing `/ws/seats` realtime endpoint with additive sensor-health fields for every configured seat: health state and optional `lastSeenAt`. Existing seat fields and the array-shaped snapshot contract SHALL remain available so current seat consumers can ignore the added fields. A connection or reconnection SHALL receive the complete current combined snapshot, and accepted sensor messages or health-age transitions SHALL deliver a later current combined snapshot without requiring a page reload. The existing endpoint SHALL retain the dashboard's unchanged access behavior; adding server-side session or handshake authorization is outside this change.

#### Scenario: Administrative client connects
- **WHEN** a dashboard client establishes or re-establishes `/ws/seats`
- **THEN** the seat array contains every configured seat's existing data plus its health state and optional `lastSeenAt`

#### Scenario: Heartbeat arrives
- **WHEN** a valid message updates a configured sensor's liveness
- **THEN** connected `/ws/seats` clients receive a current combined snapshot sufficient to refresh its status and last-seen presentation

### Requirement: Sensor health is independent of occupancy
Changes to sensor health SHALL NOT directly alter seat occupancy, complete occupancy history, or replace the existing inactivity rules.

#### Scenario: Occupied sensor becomes unreachable
- **WHEN** an occupied seat's sensor transitions to `STALE` or `OFFLINE`
- **THEN** the health transition itself does not mark the seat free or complete its occupancy interval

#### Scenario: Heartbeat arrives for a free seat
- **WHEN** the backend accepts a heartbeat for a free seat
- **THEN** the seat remains free while the sensor health becomes or remains `ONLINE`
