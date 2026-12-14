# Spec Delta

## MODIFIED Requirements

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
