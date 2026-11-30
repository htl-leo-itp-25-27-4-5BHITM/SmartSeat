# Administration and Access Control Specification

## Purpose

Defines authenticated administrative access and protects every operation that changes SmartSeat catalog, state, configuration, or development data.

## Requirements

### Requirement: Administrator authentication
The system SHALL verify an administrator's submitted username and password and SHALL establish a server-recognized authenticated session only after successful verification.

#### Scenario: Valid credentials
- **WHEN** an administrator submits valid credentials
- **THEN** the system establishes an authenticated session without returning the stored password representation

#### Scenario: Invalid credentials
- **WHEN** a submitted username is unknown or its password is invalid
- **THEN** the system returns an indistinguishable authentication failure and does not establish a session

### Requirement: Server-side authorization
The system SHALL enforce authorization on the server for every operation that changes seats, authoritative state, inactivity duration, accounts, or synthetic history.

#### Scenario: Unauthenticated modification
- **WHEN** an unauthenticated client calls a protected modification endpoint directly
- **THEN** the system rejects the request without changing data

#### Scenario: Authenticated modification
- **WHEN** an authenticated administrator submits a valid protected operation
- **THEN** the system performs the operation and returns its observable result

### Requirement: Session termination
Administrative sessions SHALL expire after the configured session lifetime and SHALL be explicitly terminable through logout.

#### Scenario: Logout
- **WHEN** an administrator logs out
- **THEN** the server invalidates the session and later protected requests using it are rejected

#### Scenario: Session expiry
- **WHEN** the configured session lifetime elapses
- **THEN** the server requires the administrator to authenticate again before performing protected operations

### Requirement: Credential protection
The system SHALL store passwords using an adaptive one-way password hash and SHALL not include passwords, password hashes, or broker credentials in API responses or ordinary logs.

#### Scenario: Inspect account response
- **WHEN** an account-related response or log entry is produced
- **THEN** it contains no plaintext password, password hash, or reusable secret

### Requirement: Inactivity duration administration
An authenticated administrator SHALL be able to read and change the inactivity duration, the administrative interface SHALL identify the value as seconds, and the system SHALL accept only whole-second values greater than ten.

#### Scenario: Display duration value
- **WHEN** an authenticated administrator views the inactivity-duration control
- **THEN** the interface identifies the value and accepted input unit as seconds

#### Scenario: Valid duration update
- **WHEN** an administrator submits a whole-second duration greater than ten
- **THEN** the new duration is persisted and used for subsequent timeout evaluations

#### Scenario: Invalid duration update
- **WHEN** an administrator submits a duration of ten seconds or less or a non-integer value
- **THEN** the system rejects the request and preserves the existing duration

### Requirement: Responsive administrative workspace
The administrative workspace SHALL keep all authorized controls and results readable, reachable, and operable at supported desktop, laptop, and phone viewport sizes.

#### Scenario: Medium viewport
- **WHEN** the dashboard no longer fits its full wide-screen column layout
- **THEN** panels reflow without compressing inputs or buttons below a usable size

#### Scenario: Narrow viewport
- **WHEN** an administrator uses the dashboard on a phone-sized viewport
- **THEN** panels form a readable single-column flow and the page can scroll to every control

#### Scenario: Leaderboard exceeds available height
- **WHEN** leaderboard entries exceed the panel's available height
- **THEN** the entries can be scrolled without being clipped or covering other dashboard controls

### Requirement: Administrative audit information
The system SHALL record the time, authenticated administrator identity, target, and result of each state correction or configuration change.

#### Scenario: Configuration change succeeds
- **WHEN** an administrator changes a seat name or inactivity duration
- **THEN** an audit record identifies who changed which value and when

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
