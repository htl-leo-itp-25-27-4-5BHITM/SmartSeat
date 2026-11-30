# Tasks

## 1. Backend synchronization

- [x] 1.1 Publish timeout release after successful commit and verify that manual release follows the same rule. Add a transaction-level regression test that reads saved history upon notification and confirms a rolled-back release emits no success notification.
- [x] 1.2 Add and document the live analytics read with committed completed buckets and active starts from one database snapshot, configured date and time zone, server time, and absolute hour ranges. Verify empty history with an active seat, release during a read, and the existing date-based API response and empty behavior.

## 2. Browser chart

- [x] 2.1 Add a pure calculation for elapsed active overlap using absolute hour ranges and a server time anchor. Test the 14:10 to 14:25 example, combined totals and caps, intervals spanning hours and midnight, daylight-saving ranges, and a browser time zone different from the application's.
- [x] 2.2 Implement today's live mode and application-local date rollover in the public Chart. Update the existing chart instance and accessible values from a shared model. Verify visible updates without saved history, zero chart requests across multiple five-second ticks, and unchanged values as the timer runs while a historical date is selected.
- [x] 2.3 Wire seat WebSocket invalidation, post-commit release reconciliation, paused status, and reconnect to the chart read lifecycle. Verify that health-only messages and repeated active starts trigger zero chart requests, rapid invalidations do not apply stale responses, and navigation, request errors, or connection loss during a fetch preserve the correct chart date and recovery behavior.

## 3. End-to-end verification

- [x] 3.1 Use a real or simulated sensor with the running SmartSeat app. Verify that today's chart increases across several ticks with zero corresponding chart requests, a seat release hands off to saved history without a temporary omission or double count, and reconnect after an offline release resumes from current data. Verify the plotted percentages match the accessible values.

## Verification on 2026-11-30

- The backend transaction tests verified release after commit, rollback without notification, and a consistent read during a pending release.
- Browser tests exercised the packaged Quarkus app with PostgreSQL, Mosquitto, and the terminal sensor simulator. Active values increased without REST polling. The chart and accessible values agreed through timeout release, disconnect, and recovery.
- A controlled browser clock and delayed responses verified the Europe/Vienna day boundary from Pacific/Honolulu, coalesced invalidations, protection against stale responses, and recovery after failed reads or navigation.
