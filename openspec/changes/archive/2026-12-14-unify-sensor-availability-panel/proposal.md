# Proposal

## Why

The seven-day availability timeline replaced the leaderboard, but administrators still have to match each seat across two cards to compare current health with outages. Combining them gives the timeline the full height of the right column.

## What Changes

- Remove the standalone Sensorstatus card. Show each seat once in Sensorverfügbarkeit with its live state, last-seen age when available and selected-day timeline.
- Label live information clearly even when viewing a past date. Keep the dashboard connection indicator visible.
- Stretch the panel alongside both left-hand cards and distribute spare height across rows. Keep the stacked phone layout and page scrolling.
- Preserve the seven-day controls, interval details, daily summaries and independent live updates.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `administration-and-access-control` will define the unified administrative panel, responsive layout and distinction between current health and recorded history.

## Impact

Changes affect dashboard markup, styles, JavaScript rendering, frontend tests and the layout fixture in `project/quarkus-java`. The existing WebSocket, history endpoint, authentication, MQTT and storage contracts remain unchanged.
