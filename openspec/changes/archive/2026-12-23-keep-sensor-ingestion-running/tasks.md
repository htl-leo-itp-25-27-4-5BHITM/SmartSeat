# Tasks

## 1. Processing failure isolation

- [x] 1.1 Extend `verify-release.mjs` with a database outage while the broker stays available: block the runtime role from logging in and end its connections, send a heartbeat, restore access, and send another one. Run it against the unchanged backend and record that the second heartbeat does not arrive. If it does arrive, stop and revise the design.
- [x] 1.2 Contain exceptions in `SensorService` as described in the design. Change the existing failure test to expect a consumed message, no liveness and no snapshot. Add tests for a failing snapshot that keeps liveness and for a valid message after a failure. Verify with the backend test suite.
- [x] 1.3 Add the pause after slow failures and the shorter one after slow successes. With a controlled clock, verify that waiting messages are consumed without database access for five seconds, that the next message tries again, and that fast failures for one seat do not affect another seat.
- [x] 1.4 Add the reduced failure and recovery logging. Verify with tests that repeated failures log one error with the seat identifier, that recovery is logged once, and that neither payload nor credentials appear.
- [x] 1.5 Verify that the outage step from 1.1 now passes without an application restart.

## 2. Bounded processing time

- [x] 2.1 Set the production socket timeout. Verify that the application still starts in development mode with H2 and in the release check with PostgreSQL.
- [x] 2.2 Extend the release check by pausing the database container for longer than the timeout and resuming it. During the pause, send more than 128 messages. Verify that liveness stays healthy, that none of the waiting messages changes occupancy after recovery, and that a later heartbeat is processed without an application restart.

## 3. Stopped consumer detection

- [x] 3.1 Add the liveness check and extend `MqttHealth`. Unit tests cover never connected, running, broker disconnected, and stopped after running.
- [x] 3.2 Verify against a real broker that a consumer terminated by a test-only failure is reported as `DOWN` by `/q/health/live` and `/q/health/group/mqtt`. In the release check, verify that liveness stays healthy during broker and database outages and when the application starts before the broker.
- [x] 3.3 Document the health behavior in the backend README and the operator view of a restart in the LeoCloud runbook. Verify that the documented endpoints respond as described.

## 4. Integration

- [x] 4.1 Run the complete backend test suite and release check with the built production image. Confirm that existing broker, WebSocket, history and occupancy checks still pass.
