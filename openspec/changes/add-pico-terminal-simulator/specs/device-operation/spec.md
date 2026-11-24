# Spec Delta

## ADDED Requirements

### Requirement: Simulator and physical-device acceptance boundary
The platform-independent terminal simulator MAY substitute for a physical Pico when accepting MQTT payload, timing, reconnect, backend, sensor-health, occupancy, history, realtime, and dashboard behavior through a real broker. The Raspberry Pi Pico 2 W SHALL remain the baseline production occupancy device, and simulator results SHALL NOT replace separately documented optional hardware checks for radio connectivity, GPIO input, USB serial diagnostics, electrical power, or real Pico SDK and lwIP callback behavior.

#### Scenario: Software end-to-end behavior is accepted without a Pico
- **WHEN** the simulator drives the documented MQTT contract through a real broker and the existing application path
- **THEN** software protocol and end-to-end behavior can be accepted without the Pico SDK or physical Pico hardware

#### Scenario: Hardware-specific acceptance remains open
- **WHEN** simulator-driven software acceptance succeeds but no physical device has been exercised
- **THEN** the acceptance record does not claim that radio, GPIO, USB serial, power, or real SDK/lwIP behavior passed
