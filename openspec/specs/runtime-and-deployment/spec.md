# Runtime and Deployment Specification

## Purpose

Defines the operational environment that keeps SmartSeat data durable, configuration externalized, dependencies observable, and service recovery predictable.

## Requirements

### Requirement: Durable production data
Production seat catalog, configuration, active occupancy information, accounts, and history SHALL survive application releases and application and database container restarts. Production schema changes SHALL be applied through versioned, non-destructive migrations. The first production migration SHALL be rehearsed on a restored backup and SHALL preserve the existing deployment's committed data.

#### Scenario: Application restart
- **WHEN** the application restarts normally
- **THEN** previously committed production data remains available and consistent

#### Scenario: Production startup
- **WHEN** the production service starts
- **THEN** it uses non-destructive schema migration or validation rather than dropping and recreating the schema

#### Scenario: Upgrade of an existing database
- **WHEN** a release upgrades a populated database and the application starts again after the upgrade
- **THEN** seat identities, historical records and their seat associations, accounts, configuration, and active intervals are preserved
- **AND** an active interval with sufficient timing information can still complete once under the normal inactivity rule

#### Scenario: Legacy database role handoff
- **WHEN** the verified legacy database is prepared for production migrations with separate runtime and migration roles
- **THEN** the migration role can change the SmartSeat schema and the runtime role can read and write application data and generate history IDs without schema-changing privileges
- **AND** an ownership or grant mismatch blocks the affected migration or rollout and identifies the failed role check

#### Scenario: Restart after an active interval expires
- **WHEN** the application restarts after the configured inactivity duration has elapsed since a persisted occupancy observation
- **THEN** the interval is completed exactly once at the inactivity deadline before the recovered seat state is exposed
- **AND** fresh motion accepted at or after the deadline starts a separate interval

#### Scenario: Restart before an active interval expires
- **WHEN** the application recovers an active interval before its inactivity deadline and accepts valid motion before that deadline
- **THEN** the original start time is preserved and the inactivity countdown is refreshed from the new observation

#### Scenario: Legacy interval lacks reliable recovery timing
- **WHEN** the application recovers an active interval with missing or inconsistent timing
- **THEN** seat reads and realtime snapshots report `UNKNOWN` and free-seat counts exclude the seat
- **AND** fresh valid motion starts a new interval or an explicit authorized correction establishes a known state
- **AND** the incomplete interval's known data remains available for review without producing completed history from it

#### Scenario: Bootstrap of an empty database
- **WHEN** the release initializes an empty production database
- **THEN** schema migrations create the structure and required operational defaults without creating development accounts, sample seats, or sample history

#### Scenario: Backup or migration rehearsal fails
- **WHEN** an operator cannot verify recovery from a backup held outside the production cluster or the upgrade rehearsal fails its data checks
- **THEN** the first production migration is blocked and diagnostics identify the failed check

### Requirement: Externalized configuration and secrets
Database, MQTT, network, logging, and authentication settings SHALL be supplied through deployment configuration. Production credentials SHALL be provided through secret references, and reusable production credentials SHALL be absent from committed configuration, release images, and pipeline output.

The external MQTT broker operator manages the broker's accounts and credential lifecycle. SmartSeat SHALL use the provisioned broker credential through a secret reference and verify the production subscription.

#### Scenario: Missing required secret
- **WHEN** a required production credential is absent
- **THEN** the affected component fails readiness with a diagnostic that does not reveal another secret

#### Scenario: Production configuration is reviewed
- **WHEN** an operator reviews the versioned deployment and image inputs
- **THEN** credential references identify the required secrets and their values are provisioned outside version control

### Requirement: Dependency health
The runtime SHALL expose health information that distinguishes application liveness from readiness of required dependencies such as the database and MQTT connection.

#### Scenario: Database unavailable
- **WHEN** the application process is running but cannot use its database
- **THEN** liveness may remain healthy while readiness reports the database failure

#### Scenario: MQTT unavailable
- **WHEN** the broker is unavailable
- **THEN** health information reports degraded ingestion while read-only behavior backed by available persisted data remains observable

### Requirement: Operational logging
The runtime SHALL log application startup, dependency changes, rejected sensor messages, lifecycle failures, realtime connection failures, and administrative audit events with timestamps and useful identifiers.

#### Scenario: Sensor message rejected
- **WHEN** ingestion rejects a message
- **THEN** the logs identify the rejection category and affected identifier when safely available without recording credentials

### Requirement: Realtime recovery
The runtime SHALL allow clients to reconnect to the seat-update channel after application or network interruption and obtain a fresh authoritative snapshot.

#### Scenario: Application is redeployed
- **WHEN** the service becomes available after redeployment
- **THEN** reconnecting clients receive the current catalog and states before later updates

### Requirement: Environment-specific development data
Schema recreation, seeded credentials, and synthetic history SHALL be limited to explicitly selected development or test profiles.

#### Scenario: Development profile
- **WHEN** an operator explicitly starts a development profile
- **THEN** documented seed or schema-reset behavior may run without changing production policy

#### Scenario: Production profile
- **WHEN** the production profile starts
- **THEN** the runtime neither recreates the schema nor installs documented development credentials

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

### Requirement: Change and release validation
The delivery workflow SHALL select checks for pull requests targeting `main` and pushes to `main` based on changed inputs and component dependencies. It SHALL report which checks ran or were skipped and why. Before publishing a candidate, it SHALL validate database bootstrap and upgrade on isolated PostgreSQL, rehearse recovery, and exercise the running application through real MQTT and dashboard interfaces.

#### Scenario: Required check fails
- **WHEN** selection fails or a selected check fails, is cancelled, or is skipped
- **THEN** `SmartSeat required checks` does not report success and the pull request cannot merge while the required status is unsatisfied

#### Scenario: A check is intentionally skipped
- **WHEN** selection succeeds and explicitly determines that a check is unnecessary for the changed inputs
- **THEN** the workflow reports the skip and its reason, and the required status can succeed after all selected checks pass

#### Scenario: Backend changes leave the MQTT contract intact
- **WHEN** only backend inputs change and the MQTT contract is unaffected
- **THEN** the workflow runs backend checks and skips both Pico firmware jobs and standalone simulator validation
- **AND** if the workflow publishes a release candidate, production validation still includes the simulator-driven smoke test

#### Scenario: Pico firmware changes independently
- **WHEN** Pico firmware inputs change without changing the MQTT contract
- **THEN** the workflow runs the Pico controller tests and SDK build

#### Scenario: The MQTT contract changes
- **WHEN** a change affects the shared MQTT contract
- **THEN** the workflow runs the backend and Pico checks and the simulator contract checks together

#### Scenario: Only documentation or OpenSpec changes
- **WHEN** all changed files are recognized as documentation or OpenSpec inputs and do not affect build or deployment behavior
- **THEN** the workflow runs applicable OpenSpec validation and skips product builds and publishing

#### Scenario: Safe check selection is uncertain
- **WHEN** the workflow cannot reliably classify the diff, or a shared build or workflow input changes
- **THEN** the workflow selects the full validation suite

#### Scenario: Release validation succeeds
- **WHEN** the release commit and its runnable container pass validation
- **THEN** the workflow publishes one immutable application image and records the commit and image digest for deployment

#### Scenario: Simulator-driven occupancy completes
- **WHEN** isolated release validation drives an occupancy interval through MQTT and allows it to complete
- **THEN** the WebSocket reports the occupancy transition and the history API exposes exactly one completed interval for the test seat

### Requirement: Verified LeoCloud application deployment
The workflow SHALL deploy the validated image digest to the selected LeoCloud namespace, serialize supervised and unattended production rollouts, and preserve the database workload and its storage. The first production rollout SHALL require operator approval and rehearsed recovery for the verified pre-migration and migrated schema states.

#### Scenario: First cutover has no safe fallback
- **WHEN** at least one expected schema checkpoint lacks a pullable and rehearsed production-safe fallback digest, or the operator has not approved the recovery window
- **THEN** the workflow blocks quiescing production and starting the first migration and reports the missing recovery prerequisite

#### Scenario: A queued release is stale
- **WHEN** a candidate acquires the shared production release lock and is older than the deployed release or superseded by a newer eligible commit from `main`
- **THEN** the workflow records the skip without starting migration or replacing the app

#### Scenario: Another release is already in progress
- **WHEN** a supervised or unattended release is requested while another release is changing production or awaiting a verification or recovery result
- **THEN** the first release completes or recovers before the next release can mutate production

#### Scenario: Production rollout succeeds
- **WHEN** the validated digest is deployed to LeoCloud
- **THEN** the workflow records success only after the app is ready, the dashboard is served, a WebSocket subscription returns the seat snapshot, and a known historical result remains available
- **AND** the candidate reports a fresh heartbeat from a dedicated test device through the existing MQTT and WebSocket path without changing seat occupancy or writing history

#### Scenario: MQTT smoke evidence is unavailable
- **WHEN** app and data checks pass but the dedicated device or broker cannot supply a fresh observation
- **THEN** the workflow reports verification pending, preserves DB-backed reads, and holds further promotions for supervised verification or recovery within the approved window
- **AND** if the window expires the operator is notified and promotions remain blocked until verification or recovery is recorded
- **AND** a missing heartbeat alone does not trigger automatic rollback

#### Scenario: First migration or rollout fails
- **WHEN** the first cutover fails before the migration commits or after it commits but before the candidate verifies
- **THEN** the operator verifies the remaining schema checkpoint and the recovery procedure starts its rehearsed digest with production-safe configuration and verifies the recovered service
- **AND** database restoration is a separate incident decision and the workflow records the release failure and recovery result

#### Scenario: A rollout fails after the application changes
- **WHEN** app readiness fails or release verification demonstrates a candidate regression after the app update
- **THEN** the workflow reports the failure and uses a verified previous app digest that is compatible with the current schema and safe runtime configuration, if one is available
- **AND** an operator receives the recovery result, with database restoration available as a separate incident procedure

### Requirement: Restricted unattended release access
Unattended rollout SHALL use verified recovery and authorized non-interactive access limited to selecting an approved image for the named SmartSeat application in the production namespace and reading release status. A separate controlled path SHALL execute authorized migration bundles with the migration credential.

#### Scenario: Delivery identity attempts an out-of-scope change
- **WHEN** the delivery identity attempts to change workload configuration beyond the approved image, start an arbitrary workload or migration, or access the migration credential
- **THEN** the request is denied and the deployment, database, storage, and credentials remain protected

#### Scenario: Unattended cluster access is unavailable
- **WHEN** the runner cannot reach an authorized LeoCloud release interface or the required restrictions cannot be enforced
- **THEN** the validated digest remains available for supervised deployment and the delivery workflow records that production deployment is pending

### Requirement: Frontend freshness across releases
SmartSeat SHALL serve the current public page, dashboard and their first-party scripts and styles on normal reload after a successful release. It SHALL require browsers to check for changes before reusing HTML and unversioned scripts or styles. Refreshing frontend assets SHALL preserve valid sessions and SHALL NOT require clearing cookies, browser storage or cache.

#### Scenario: Reload with cached assets after an upgrade
- **WHEN** a browser has visited both pages under this policy and reloads each page normally after a release changes the HTML, scripts and styles at the same origin
- **THEN** the public page at both / and /index.html and the dashboard at /dashboard.html use the current release's HTML and all updated local scripts and styles
- **AND** neither a hard refresh nor manual deletion of site data is required

#### Scenario: Normal reload with a valid login
- **WHEN** a signed-in administrator reloads the dashboard while the server session remains valid
- **THEN** the dashboard stays usable without signing in again and protected history keeps its private no-store policy

#### Scenario: Invalid session during an upgrade
- **WHEN** a browser loads the current dashboard with a session the server no longer recognizes
- **THEN** the existing authentication flow requests login and no protected history is exposed from the cache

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
