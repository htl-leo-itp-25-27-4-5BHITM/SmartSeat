# Design

## Context

See [proposal.md](proposal.md) for the motivation. The current workflow uses Java 21, H2 for Quarkus tests, CTest for Pico controller tests, and a Mosquitto integration test for the simulator. The quarkus-java module serves the static dashboard and REST/WebSocket endpoints in one image. Its local Kubernetes manifests describe PostgreSQL 16 on an existing PVC, with a single SmartSeat app deployment. The live schema, PVC binding, and effective configuration still need to be verified before cutover.

## Goals / Non-Goals

**Goals**

- Make the tested commit, released digest, schema version, and rollout result traceable to one release.
- Preserve committed production data through the first cutover, subsequent releases, and a compatible app rollback.
- Use one release path for supervised and unattended production deployments.

**Non-Goals**

- Pico fleet flashing, a PostgreSQL major-version upgrade, and multi-replica MQTT processing.

## Decisions

### Validate the same image that will run in production

Keep the existing checks and add the Node frontend suite, pinned OpenSpec strict validation of current changes and specs, PostgreSQL bootstrap and populated upgrade checks, and manifest validation. Configure required PR checks on `main`. Compile the Pico 2 W firmware with the supported SDK and fixture configuration when firmware inputs change. Physical device acceptance stays in the firmware release workflow.

Run the release gates against the exact `main` commit. Build its app image once, start that image against isolated PostgreSQL and Mosquitto, and drive occupancy through the terminal simulator on `pico-data`. Verify the initial `/ws/seats` snapshot, occupied and free transitions, and one completed history record. Publish the tested image to GHCR using the workflow token and record its digest. An ephemeral Kubernetes rehearsal, such as Minikube, validates the manifests and rollout script before the first LeoCloud release. A separate permanent staging namespace would also work if LeoCloud provides one. The existing H2 and simulator-only checks provide fast feedback and stay useful alongside this coverage.

### Migrate PostgreSQL before replacing the app

Use Flyway versioned SQL and a serialized migration step with its own database role. Quarkus runs production with Hibernate `validate` and SQL loading disabled. A runtime role with data access and no schema ownership limits the effect of configuration mistakes. Running migrations on app startup is simpler, but an explicit step reports failures before the app is replaced and keeps database privileges separate. Disable automatic baseline and clean in production.

Build the first migration from the verified legacy PostgreSQL schema. Compare table and column types, keys, indexes, and ID generators, including the identifiers used by history. Once the legacy schema matches, register that database at the initial version and apply later migrations. Empty databases run the initial migration normally. Supply the required `Duration` row on bootstrap and preserve the operator's existing value. Provision real accounts and the seat catalog explicitly. Keep schema resets, imported demo fixtures, and synthetic-history generation behind explicit dev/test configuration.

Rehearse the role transition on the restored database with legacy ownership intact. An authorized database operator transfers ownership of the inventoried SmartSeat schema and objects, including identity generators, to the migration role and verifies the effective grants. Grant the runtime role the schema, table, and sequence access it needs for current and future migrations. Check for inherited ownership or schema-changing privileges, including membership in the migration role. Verify under the actual runtime role that a new history row receives a generated ID and that schema changes are denied. A role setup or schema mismatch blocks baselining or rollout at the affected checkpoint.

### Recover active occupancy before serving the first snapshot

Persist the last accepted occupancy observation with the active interval in the same transaction, using the existing database row lock. Recover the deadline from that observation and the committed inactivity duration using absolute instants. Settle overdue intervals before exposing seat state or accepting new observations. Commit one history record and the free state atomically, timestamping completion at the deadline. Motion received after the deadline starts a separate interval. Motion before the deadline refreshes the original interval. Apply the same deadline check under the seat lock if motion and timeout handling meet during startup. This keeps the result consistent across a retry, an immediate observation, and a deadline that falls on the previous local date.

A legacy interval with insufficient or inconsistent timing surfaces as `UNKNOWN` in seat reads and WebSocket snapshots and is excluded from free-seat counts. Preserve its known start and other available timing as an incomplete recovery record. Fresh valid motion starts a new interval from its acceptance time. An explicit authorized correction can establish a known free or occupied state. Both paths retain the incomplete record without creating a completed history entry from it. Heartbeats update transient device `lastSeenAt` only. [Seat lifecycle spec](../../../specs/seat-state-lifecycle/spec.md) · [Backend runbook](../../../../project/quarkus-java/README.md)

### Rehearse a safe fallback before quiescing production

Use additive migrations through the rollback window. Rehearse a pinned fallback digest with production-safe settings, the rotated PostgreSQL credentials, the configured broker credentials, and the same sensor compatibility mode against both the verified pre-migration schema and the committed target schema. Use checkpoint-specific digests if one image cannot support both. A minimal safety release based on the previous app can provide the fallback if the previous image cannot run safely. Verify startup, representative reads and writes, history, and active-interval recovery against the migrated data. The old reset-enabled manifest is unsafe. The first cutover stays blocked until the team has pulled and rehearsed each required digest and recorded the maximum interruption, the operator who can trigger recovery, and the restore evidence.

Apply the pending first-cutover schema migrations in one transaction after the verified baseline. Review the bundle for operations that cannot participate in that transaction before approving it. Record the last confirmed schema checkpoint, effective configuration, and compatible digest. Rehearse failure before the migration commits and after it commits but before the candidate verifies. For an unexpected intermediate state, pause and verify the actual schema before selecting a digest. Database restoration remains a separate incident decision because it can discard writes committed since the backup.

### Separate committed configuration from credentials and state

Version sanitized app manifests and production infrastructure definitions. Use Kubernetes Secret references for DB and MQTT credentials and an ignored `.env` for local Compose. Check the build context, packaged configuration, and workflow output for embedded credentials. Rotate the actual PostgreSQL role credential on the existing database. Changing the PostgreSQL container's initialization environment alone leaves an existing role credential in place. The external MQTT broker operator manages its accounts and credential lifecycle. SmartSeat references the existing broker credential from a Kubernetes Secret and verifies the production subscription and dedicated device heartbeat.

Give the CI runner access to a pre-provisioned release executor that accepts an approved digest and exposes rollout status. The executor verifies the release record and is restricted to the named SmartSeat deployment and the app container image field. Enforce that field restriction with admission or an equivalently constrained platform interface. The CI identity cannot edit workload specs or submit arbitrary Jobs, and cannot change Secret references, volume mounts, service accounts, or command arguments through the executor. Run migrations through a separate controlled execution path that accepts the approved migration bundle and keeps the migration credential unavailable to the CI and runtime identities. Database, PVC, and namespace administration stay with operators. Store private registry pull credentials independently from the GitHub publishing token when a private package is used. [Kubernetes RBAC guidance](https://kubernetes.io/docs/concepts/security/rbac-good-practices/#workload-creation) · [GitHub image publishing](https://docs.github.com/en/actions/tutorials/publish-packages/publish-docker-images)

### Use a supervised first rollout and verify real service behavior

Start with operator approval and an explicitly selected LeoCloud context and namespace. Use a GitHub production environment when its protection features are available. Both triggers acquire the same production release lock in the release procedure, from eligibility through migration, rollout, and verification or recovery. Verify the commit-to-digest record and protected `main` ancestry under the lock before the first production mutation. Skip a candidate superseded by a newer eligible commit or older than the deployed release. Recheck before any app-only update that has not yet started changing production. Once a migration or replacement starts, complete or recover that release before accepting another. Record the current release phase on durable storage so reruns and operator handovers resume from the confirmed checkpoint. Intentional rollback uses the recorded compatible digest through the recovery path. Start with one app replica and `Recreate` and verify the old app has stopped before its replacement starts consuming MQTT or running timers.

Use process liveness, DB-backed readiness, and a separate MQTT status or ingestion check. An unavailable broker can degrade ingestion while the app still serves historical data. Verify the dashboard, the first WebSocket seat snapshot, and exact known historical data for a closed date through the existing Ingress. Provision a dedicated envelope-capable test device mapped to a test seat before cutover. Use a heartbeat on the configured production broker and `pico-data`, then verify the candidate's WebSocket reports a newer `sensorLastSeenAt` for that seat after the check starts. Verify the heartbeat leaves occupancy and history unchanged. This works during idle periods and when the rest of the fleet uses only legacy motion. Preserve the mixed-firmware compatibility setting for the app and fallback.

If the test device or broker cannot supply fresh evidence and the other checks pass, record `verification pending` with the cause. Keep DB-backed reads available and hold further promotions in the release record while the operator retries the heartbeat or uses the rehearsed recovery path within the approved window. If that window expires, escalate to the designated operator and keep promotions blocked until a verification or recovery result is recorded. Missing evidence alone does not trigger automatic rollback. A demonstrated app regression triggers recovery. Record success only after the candidate passes all checks.

Enable unattended delivery after confirming that the runner can reach the authorized release interface, the restrictions are enforced in LeoCloud, and recovery has been rehearsed. If LeoCloud cannot support the restricted path or the runner cannot reach it, keep the same procedure supervised. Ingress reachability is checked independently. [LeoCloud user manual](https://cloud.htl-leonding.ac.at/html/user-manual.html)

## Risks / Trade-offs

- **An unknown live schema or reset configuration** → Confirm the effective deployment and compare the restored schema before baselining or restarting. A mismatch stops the cutover for investigation.
- **Loss of the LeoCloud PVC or namespace** → Keep encrypted backups outside LeoCloud, record the owner and retention, and periodically prove restore. A backup on the production volume shares its failure mode.
- **Short service interruption** → Rehearse a maintenance-window cutover. During the first final snapshot and handover, stop application writes and confirm the last committed data is present after startup. Record the ingestion gap separately from saved history.
- **Failure after a schema change** → Use the compatible app rollback with the database in place. A database restore requires an explicit incident decision because writes after the backup can be lost.

## Migration Plan

1. Identify the live namespace, database, schema ownership, PVC, current image, effective settings, and sensor compatibility mode. Verify the backup destination, take an encrypted off-cluster PostgreSQL dump, and restore it into an isolated environment. Capture row counts and stable records for completed history, seat associations, catalog, accounts, configuration, and active intervals.
2. Rehearse role handoff, baselining, migrations, credential transition, safe startup, app/database restarts, and recovery from both schema checkpoints on the restored copy. Compare saved records and test a new occupancy completion under the runtime role. Verify the candidate and fallback digests, the dedicated test heartbeat, and the operator's recovery window before approving production quiescence.
3. During the supervised cutover, acquire the shared release lock, check release eligibility, and quiesce application writes with restart prevented for the old unsafe configuration. Capture the final backup and baseline, coordinate PostgreSQL credential rotation, and run the verified migration bundle. Deploy the tested digest and check readiness, Ingress, known history, and the fresh heartbeat before recording success. Keep release evidence free of secrets and raw production data.
4. On migration or app failure, stop promotion and reconcile the actual schema with the last confirmed checkpoint. Redeploy its rehearsed digest with the safe configuration and verify the recovered app. On `verification pending`, keep the candidate under supervision for the agreed window and record the eventual verification or recovery result. Schedule off-cluster backups and restore drills. Enable unattended rollout after the supervised rollout, recovery rehearsal, and approved access checks pass.

## Open Questions

- Confirm the actual LeoCloud namespace, PostgreSQL version and schema ownership, active PVC, off-cluster backup destination, and dedicated test seat during deployment preflight.
- Confirm which restricted release interface LeoCloud can support and how the runner can reach it before enabling unattended rollout.
