# Runtime and Deployment Delta

## MODIFIED Requirements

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

## ADDED Requirements

### Requirement: Change and release validation
The delivery workflow SHALL require OpenSpec, backend, frontend, Pico, and simulator checks before merge. It SHALL validate production database bootstrap and upgrade on isolated PostgreSQL and exercise the running application through the real MQTT and dashboard interfaces before a release can deploy.

#### Scenario: Required check fails
- **WHEN** a pull request fails a required check
- **THEN** the pull request cannot merge while the check is failing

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
