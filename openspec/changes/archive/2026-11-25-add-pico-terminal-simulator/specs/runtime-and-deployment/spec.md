# Spec Delta

## ADDED Requirements

### Requirement: Simulator-assisted development and acceptance deployment
Deployment documentation SHALL provide repeatable commands for running the terminal simulator against either a locally startable or externally configured real MQTT broker and the existing Quarkus backend. The documented topology SHALL remain `simulator -> MQTT broker -> existing backend -> /ws/seats -> existing dashboard`, use only `pico-data`, and require no simulator-specific backend endpoint or alternate transport. The documentation SHALL cover at least idle operation, continuous motion, disconnect, reconnect, and a mixed legacy/envelope rollout, and SHALL keep broker credentials out of commands, logs, captures, and committed examples.

#### Scenario: Local development acceptance
- **WHEN** an operator follows the local-broker instructions without Pico tooling or hardware
- **THEN** the simulator can exercise the existing backend and dashboard using the production MQTT contract

#### Scenario: External broker acceptance
- **WHEN** an operator supplies an external broker through documented command-line options or environment variables
- **THEN** the same simulator scenarios run without changing MQTT topic, backend routes, WebSocket endpoint, or protocol

#### Scenario: Credentialed broker documentation
- **WHEN** a broker requires authentication
- **THEN** the documented workflow obtains credentials from non-committed configuration and does not print or embed them in acceptance artifacts
