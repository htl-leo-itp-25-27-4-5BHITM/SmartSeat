# Proposal

## Why

SmartSeat's GitHub Actions workflow builds and tests the project, but publishing and deploying the application still depend on manual steps. The current backend defaults and deployment files can recreate PostgreSQL tables at startup and contain plaintext credentials, so automating the current rollout would put saved occupancy history and other production data at risk.

## What Changes

- Require pull-request checks for OpenSpec, the backend and web dashboard, the Pico firmware, and the simulator. Add PostgreSQL bootstrap and upgrade tests and exercise the full MQTT-to-dashboard path with isolated services.
- Adopt versioned PostgreSQL migrations with a rehearsed ownership handoff from the legacy role. Verify that catalog, accounts, configuration, completed history, and active occupancy survive the upgrade and restarts. Recover expired intervals at their inactivity deadline and keep incomplete legacy intervals available for review without adding them to completed history.
- **BREAKING** for existing production installations using embedded credentials, schema reset, or demo seeding. Operators provision database and MQTT credentials externally before deploying the new release. Commit deployment manifests with secret references and coordinate rotation of credentials exposed in earlier files and images.
- Publish an immutable SmartSeat container image to GHCR after validation on `main`. Serialize supervised and unattended promotions, reject stale releases, and verify the live app using service and data checks plus a fresh heartbeat from a dedicated test device.
- Require a supervised first rollout with a rehearsed safe fallback for each database state the cutover can leave behind. Enable unattended deployment after verifying recovery, LeoCloud API connectivity, and a release identity limited to approved image changes through a controlled path.

## Capabilities

### New Capabilities

### Modified Capabilities

- `runtime-and-deployment`: Require release validation, durable PostgreSQL upgrades with tested recovery, secret-backed production configuration, and verified LeoCloud deployment and rollback.

## Impact

GitHub Actions, GHCR, the Quarkus runtime and database configuration, PostgreSQL, local Compose, and LeoCloud workloads and runbooks are affected. The release checks exercise the existing REST, WebSocket, and MQTT contracts. The first production rollout requires access to the actual database and a working backup destination outside LeoCloud.
