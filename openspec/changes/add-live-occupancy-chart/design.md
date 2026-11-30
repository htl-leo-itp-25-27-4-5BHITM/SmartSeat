# Design

## Context

See [proposal.md](proposal.md) and the [analytics spec delta](specs/history-and-analytics/spec.md). The public Chart fetches completed hourly utilization from `/api/dashboard/history/occupancy/{date}` and recreates its Chart.js instance after a successful fetch. The public page already receives canonical state and absolute `occupiedSince` values through `/ws/seats`. The scheduled inactivity release currently broadcasts from inside its transaction, so another request can observe the broadcast before it can read the saved history.

## Goals / Non-Goals

- Keep the chart's five-second update local to the browser and use the existing seat connection to signal data changes.
- Keep active state and completed history consistent across initialization, release, and reconnect.
- Keep the existing history response, sensor protocol, and chart metric compatible with their current callers. Use the existing Chart.js dependency and history storage.

## Decisions

### 1. Initialize today from one committed analytics snapshot

Add a public read at `GET /api/dashboard/history/occupancy/live`. Return the configured time zone, local date, server `asOf` instant, absolute hour boundaries for that date, catalog seat IDs and names, completed occupied seconds by seat-hour, and the current absolute `occupiedSince` for each valid occupied seat. Return catalog and runtime metadata even when there is no history. Build the completed buckets and active interval set from one committed database snapshot. A single read of the relevant seats and history rows can provide this guarantee.

The combined snapshot keeps a release visible as either active or completed even when it races with the initial load. Independent history and WebSocket inputs could disagree during that transition. The existing date-based history route continues to serve clients that need completed history only.

### 2. Render elapsed time locally using the application clock

Anchor estimated server time at `asOf` when each live response arrives and advance it by monotonic browser elapsed time. Approximately every five seconds while synchronized and visible, intersect each active interval with the server-provided hour boundaries and add its overlap in seconds to the cached completed buckets. Apply the 3,600-second cap and convert to a percentage at render time. Absolute boundaries handle the skipped hour on a spring clock change and map both occurrences of a repeated hour to the existing local hour label and cap. A session starting before midnight contributes from the new day's start.

Update the existing chart instance and the accessible values from the same model. Announce connection and chart status changes through a small status element instead of announcing the full set of values on every tick. The application date controls live eligibility and automatic rollover for users viewing today. Schedule a separate rollover action at the server-provided day boundary. Manually selected historical dates stay selected and use the existing history route.

### 3. Refresh on meaningful events and apply the result atomically

Use the existing WebSocket's first full snapshot after connecting or reconnecting, plus subsequent changes to seat identity, name, canonical state, or active start, to invalidate the active live read. Ignore health-only messages and repeated occupancy updates with the same start. Opening today's Chart, returning to today, and the application date rollover also request a fresh snapshot. The five-second render timer makes zero REST calls. Historical dates fetch on selection or reopening and do not react to live events.

Publish inactivity completion after a successful transaction commit, as required by the existing lifecycle spec. Verify that manual correction publishes after commit as well. Coalesce invalidations during an in-flight request and issue a follow-up when necessary. Reject late responses for a superseded date, view, or connection. Freeze the last rendered chart while a release is being reconciled, then commit the new completed buckets and active baseline together. This ensures the interval stays visible during the handoff and contributes once when it finishes.

Pause the timer and show a textual paused state when the live socket drops or a refresh fails. Reconnect the public socket and wait for its first complete snapshot before resynchronizing the live view. Also allow resynchronization on returning to the view or restoring tab visibility if the latest read failed. Keep requests event-driven and reuse current values while recovery is pending.

## Risks / Trade-offs

- **Refresh during concurrent releases.** Reading committed seats and history together avoids inconsistent data. Coalescing and rejecting superseded responses keeps late results from overwriting newer state.
- **Legacy history at a daylight-saving boundary.** Stored history uses a local end timestamp and elapsed seconds. The final saved value can differ from the provisional allocation where that local timestamp is ambiguous. Saved history is authoritative at reconciliation. This change preserves compatibility with those stored rows and their current bucket policy.
- **Socket or tab suspension.** Pausing on a disconnected socket and resynchronizing on tab return keeps old values visible with an accurate status. The monotonic calculation avoids accumulating timer drift.

## Migration Plan

Deploy the Quarkus read and public Chart changes together. The change requires no schema migration. Roll back the application build to restore the previous Chart behavior.
