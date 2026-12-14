# Proposal

## Why

The five-seat dashboard spends much of its height on rename tiles and repeated interval menus, leaving little room for the inactivity form or bottom margin. SmartSeat also serves HTML, JavaScript and CSS with a one-day immutable cache policy, so a normal reload can leave users on an older interface.

## What Changes

- Match the bottom dashboard padding to the side padding. Shorten the seat tiles and give the inactivity controls more vertical separation while keeping five seats visible at 100% zoom.
- Remove interval dropdowns from every sensor row. Let administrators inspect timeline segments directly with a pointer, keyboard or touch while retaining live readings, daily totals and all seven dates.
- Make normal reloads of both the public page and dashboard retrieve the current HTML, first-party scripts and styles without clearing cookies or site data.
- Verify page dimensions and keyboard access with realistic data, then test an upgrade with a warm browser cache.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `administration-and-access-control` covers dashboard spacing and direct interval inspection.
- `runtime-and-deployment` covers frontend freshness across releases.

## Impact

The change touches SmartSeat's two HTML entry points, dashboard styles and timeline logic, static resource delivery and regression tests in `project/quarkus-java`. Authentication, session lifetime, sensor data, MQTT and database schemas remain unchanged.
