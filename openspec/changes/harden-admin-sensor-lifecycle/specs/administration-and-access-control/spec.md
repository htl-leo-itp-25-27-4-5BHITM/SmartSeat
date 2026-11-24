# Spec Delta

## ADDED Requirements

### Requirement: Administrative sensor-health presentation
The existing administrative dashboard SHALL present every configured sensor with its seat name, textual health state of `UNKNOWN`, `ONLINE`, `STALE`, or `OFFLINE`, and a human-readable last-seen age when available. The presentation SHALL update without a page reload, remain usable at supported viewport sizes, and SHALL NOT rely on color alone. This change SHALL retain the dashboard's existing login and access behavior rather than introducing a new server-side session or WebSocket authorization mechanism.

#### Scenario: Administrator opens dashboard
- **WHEN** an administrator passes the dashboard's unchanged existing client login and opens the administrative workspace
- **THEN** a sensor-health element shows every configured sensor and its current textual health state

#### Scenario: Sensor becomes unreachable
- **WHEN** a displayed sensor transitions from `ONLINE` through `STALE` to `OFFLINE`
- **THEN** the dashboard updates its textual state and last-seen age without requiring a page reload

#### Scenario: Sensor recovers
- **WHEN** a valid message restores an unreachable sensor to `ONLINE`
- **THEN** the dashboard promptly reflects the recovered state and current last-seen information

#### Scenario: Compatibility-enabled startup
- **WHEN** legacy compatibility is enabled and a configured sensor has not sent an envelope during the current backend process
- **THEN** the dashboard shows it as textual `ONLINE` with a green indicator even when no message or last-seen timestamp is available

#### Scenario: Compatibility-disabled sensor has never reported
- **WHEN** legacy compatibility is disabled and a configured sensor has no accepted message history
- **THEN** the dashboard identifies it as `UNKNOWN` instead of claiming that it is online or unplugged

#### Scenario: Narrow viewport
- **WHEN** an administrator views sensor health on a phone-sized viewport
- **THEN** every sensor's name, state, and available last-seen information remains readable and reachable

