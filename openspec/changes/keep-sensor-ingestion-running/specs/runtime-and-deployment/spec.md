# Spec Delta

## ADDED Requirements

### Requirement: Stopped sensor consumer detection
The runtime SHALL report failed liveness and a failed MQTT health group if the sensor consumer had been running and has stopped permanently. This SHALL apply regardless of why the consumer stopped. An unavailable broker or database SHALL NOT by itself fail liveness while the consumer is running or waiting for its first broker connection.

#### Scenario: Consumer stops permanently
- **WHEN** the sensor consumer terminates while the broker connection still exists
- **THEN** the MQTT health group and application liveness report a failure so that the platform can restart the application

#### Scenario: Broker is unavailable
- **WHEN** the broker connection is lost after the consumer had been running
- **THEN** the MQTT health group reports degraded ingestion and liveness remains healthy

#### Scenario: Broker is unavailable at startup
- **WHEN** the application starts and cannot reach the broker yet
- **THEN** liveness remains healthy while the application keeps trying to connect
