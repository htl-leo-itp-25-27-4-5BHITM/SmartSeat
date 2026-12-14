# Tasks

## 1. History storage and recording

- [x] 1.1 Add PostgreSQL migration, indexes, constraints, grants and H2 mappings for health intervals and the monitoring checkpoint. Verify upgrade from V4 and fresh schema validation.
- [x] 1.2 Record transitions on receipt and age evaluation. Test threshold boundaries, concurrent updates, duplicate heartbeats, compatibility assumptions and independence from occupancy.
- [x] 1.3 Implement checkpoints and recovery. Simulate restart and write failures and verify UNKNOWN gaps without losing earlier intervals.
- [x] 1.4 Schedule daily and startup cleanup. Verify repeated execution, expired rows, crossing and open intervals and missed midnight runs.

## 2. Daily query and access

- [x] 2.1 Establish expiring administrator sessions at login. Test direct requests with missing, forged, expired and unauthorized credentials.
- [x] 2.2 Implement date validation, interval clipping and duration summaries. Test both Vienna clock changes, zero known time and the 75 percent example.
- [x] 2.3 Expose the protected daily endpoint and verify response fields, cache controls, invalid date errors and isolation from public occupancy reports.

## 3. Dashboard

- [x] 3.1 Replace leaderboard markup, styles and fetches with the seven-day selector, aligned timelines, legend, accessible details and per-seat summaries. Update layout fixtures.
- [x] 3.2 Implement live refresh, reconnect, midnight rollover, stale response handling, retry and reauthentication. Test historical selection and blank future time.
- [x] 3.3 Verify keyboard, touch and pointer access on phone, laptop and desktop including short events, many rows and seat editing during live updates.

## 4. Integration and rollout

- [x] 4.1 Run backend and dashboard regression suites. Use the MQTT simulator to verify silence and recovery without an open dashboard, then compare history with live state.
- [x] 4.2 Document deployment order, seven-day retention, checkpoint precision, missing data and rollback cleanup. Verify migration and cleanup with repeated sensor transitions.
