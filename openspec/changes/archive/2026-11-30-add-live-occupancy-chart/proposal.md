# Proposal

## Why

SmartSeat's public Chart shows an occupancy interval only after the seat is released. Visitors looking at today's hourly utilization should be able to see time accumulate during an ongoing session.

## What Changes

- Include elapsed time from active sessions in today's per-seat hourly utilization. Update the visible chart and its accessible values about every five seconds while live data is current.
- Show whether today's chart is live or paused. Keep the last rendered values on interruption and refresh from current data when the connection recovers.
- Replace a completed session's provisional contribution with saved history in a single chart update.
- Continue to show completed history for dates other than today, using the configured application time zone to determine today.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `history-and-analytics` adds live hourly utilization to today's public Chart and updates its empty-state rules to account for active sessions.

## Impact

- Public Chart navigation, Chart.js rendering, accessible values, connection status, and use of the existing seat WebSocket.
- Quarkus history analytics gains an additive live read. Timeout completion publication must satisfy the existing post-commit lifecycle requirement so the chart can reconcile with saved history.
- Existing history API clients, completed-session averages and counts, and the MQTT contract retain their current behavior.
