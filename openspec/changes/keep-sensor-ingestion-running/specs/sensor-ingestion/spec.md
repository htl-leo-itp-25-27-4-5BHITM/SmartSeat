# Spec Delta

## ADDED Requirements

### Requirement: Processing failure isolation
A failure while processing one valid sensor message SHALL NOT stop the processing of later messages. The service SHALL consume the failed message without retrying it. It SHALL log the first failure of a series with seat identifier, message type and failure category, and the recovery, without credentials or the raw payload. If the seat update fails, the message SHALL NOT establish liveness. If only the realtime update fails after the seat update succeeded, the recorded liveness SHALL remain.

#### Scenario: Database fails during a message
- **WHEN** a valid message arrives while the database is unavailable
- **THEN** the first such failure is logged, the message is consumed, and occupancy and `lastSeenAt` remain unchanged

#### Scenario: Database becomes available again
- **WHEN** the database recovers and the sensor sends its next valid message
- **THEN** the message is processed normally and the sensor becomes `ONLINE` without an application restart

#### Scenario: Database outage lasts several minutes
- **WHEN** several sensors keep sending while every database operation fails slowly for ten minutes
- **THEN** the consumer keeps running, and messages that waited during the outage do not refresh occupancy or liveness after recovery

#### Scenario: Realtime update fails
- **WHEN** a heartbeat has been accepted and the following snapshot delivery fails
- **THEN** `lastSeenAt` keeps the new reception time and later messages are processed

### Requirement: Bounded processing time
In production, a database connection that stops responding SHALL NOT block sensor message processing for more than 15 seconds per database operation. The affected message SHALL then be handled as a processing failure.

#### Scenario: Database connection hangs
- **WHEN** an established database connection stops answering while a message is processed
- **THEN** the operation fails within 15 seconds and processing continues with the next message
