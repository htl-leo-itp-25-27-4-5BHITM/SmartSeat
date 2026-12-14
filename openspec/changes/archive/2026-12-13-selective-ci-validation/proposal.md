# Proposal

## Why

SmartSeat runs Pico controller tests and the three-platform simulator build on every pull request, including changes that cannot affect those components. Selecting checks from the files changed and their dependencies would shorten feedback and reduce runner usage while preserving integration coverage and release confidence.

## What Changes

- Determine which checks apply to pull requests targeting `main` and pushes to `main`. Report what ran, what was skipped, and why. Run the full suite if the change cannot be classified safely or if shared build or workflow inputs change.
- Skip both Pico jobs for backend-only changes that leave the MQTT contract intact. Select both Pico jobs for firmware changes and run backend, Pico, and simulator checks together for MQTT contract changes.
- Select dashboard, simulator, OpenSpec, and deployment checks according to their inputs and dependencies. For recognized documentation-only or OpenSpec-only changes, run any applicable spec validation and skip product builds and publishing.
- Keep `SmartSeat required checks` as the merge gate. Fail it if check selection fails or any selected job fails, is cancelled, or is skipped unexpectedly. Accept skips explicitly authorized by successful check selection.
- Require production validation before publishing any release candidate from `main`. Keep the PostgreSQL migration and recovery rehearsals and the simulator-driven smoke test through real MQTT and the dashboard WebSocket. Preserve the existing LeoCloud approval and supervised cutover procedures.

## Capabilities

### New Capabilities

### Modified Capabilities

- `runtime-and-deployment` — Require every check affected by a change to pass before merge, with explicit handling of skipped checks and full coverage when classification is uncertain. Retain the production validation requirements for published candidates.

## Impact

- `.github/workflows/build.yaml` and the changed-file rules used to select validation jobs and determine whether a release is needed.
- The `runtime-and-deployment` OpenSpec capability and GitHub's required check for `main`.
- Runner usage for backend, dashboard, OpenSpec, Pico firmware, simulator, and production container jobs.
