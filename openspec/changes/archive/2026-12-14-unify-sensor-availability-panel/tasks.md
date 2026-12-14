# Tasks

## 1. Combine live readings and daily history

- [x] 1.1 Join snapshots and history by seat ID in availability.js. Add frontend tests for both arrival orders, reordered seats, renames and an empty catalog, asserting one row per seat.
- [x] 1.2 Render labeled live state and age using frontend-logic.js helpers. Test all four states, missing timestamps and heartbeat updates without extra history requests or lost interval focus.
- [x] 1.3 Separate history loading, failure and retry from live updates. Test a past date during recovery, late responses and failed requests, checking that live readings persist and historical totals stay tied to the selected day.

## 2. Replace the two right-hand cards

- [x] 2.1 Move the connection indicator into Sensorverfügbarkeit and remove standalone markup, summary, row helpers and obsolete dashboard.js timers. Update frontend-logic.test.js to assert one panel and verify disconnect and recovery messages.
- [x] 2.2 Update dashboard.css and dashboard-layout-fixture.html. Verify the panel spans both left cards at wide and medium widths and that spare height is distributed across rows.
- [x] 2.3 Check the phone layout with long names and the 30-seat fixture. Verify the final row and interval controls are reachable by page scrolling without horizontal overflow or nested scrollbars.

## 3. Verify dashboard interactions

- [x] 3.1 Run the frontend test suite and check keyboard, pointer and touch interval selection, seven-day navigation, midnight rollover and seat editor focus during live updates. Confirm the left controls remain usable.
