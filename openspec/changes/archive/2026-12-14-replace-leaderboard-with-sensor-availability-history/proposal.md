# Proposal

## Why

The dashboard shows current sensor health, but a recovered sensor leaves no visible trace of an outage. Administrators need to compare when sensors stopped reporting and how long each interruption lasted.

## What Changes

- Replace the dashboard leaderboard with one timeline per sensor below the live status card. Offer today and the six preceding local dates.
- Show precise intervals, online percentage, offline duration and gaps in monitoring. Keep today current while the dashboard is open.
- Record health transitions independently of dashboard sessions. Remove expired history daily and catch up after downtime.
- Provide an administrator-only daily history query. Keep existing occupancy reports available.

## Capabilities

### New Capabilities

- `sensor-availability-history`: Record, retain and query per-seat health intervals and derive daily availability.

### Modified Capabilities

- `administration-and-access-control`: Replace leaderboard layout and interactions with accessible daily timelines and restrict historical access to administrators.

## Impact

Quarkus health tracking, database schema and cleanup, dashboard REST resource, HTML, JavaScript, CSS, layout fixtures and tests change together. Existing live health thresholds, runtime reset, WebSocket schema, Pico firmware, MQTT contract and occupancy history stay unchanged.
