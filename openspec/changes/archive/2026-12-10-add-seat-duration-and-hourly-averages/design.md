# Design

## Context

The public page reads live seat snapshots from `/ws/seats`. Each occupied seat has an absolute `occupiedSince` timestamp, and the details panel already updates its elapsed duration in the browser. The List currently renders just the seat name, location, and state. The Chart has independent Quarkus reads for one historical date and for today's synchronized live state.

See [proposal.md](proposal.md), [seat availability](specs/seat-availability/spec.md), and [history and analytics](specs/history-and-analytics/spec.md) for user-facing scope.

## Goals / Non-Goals

**Goals**

- Share elapsed-time formatting between seat details and List rows.
- Reuse the hourly calculation and public chart rendering with the configured application clock.
- Maintain the existing analytics API responses and live seat availability updates.

**Non-Goals**

- Changes to sensor ingestion, occupancy timeouts, MQTT, and storage schema.
- Historical sensor coverage tracking or a school holiday calendar.

## Decisions

### Refresh elapsed time in the existing List rows

Use the canonical seat state and its absolute `occupiedSince` value to add the duration to occupied rows. Reuse the existing elapsed-time formatter and one-second UI tick. When the List is visible, update its duration text nodes in place so the current row keeps focus. New seat snapshots continue to govern state transitions. Only show elapsed time for a valid start, so an unavailable timestamp cannot appear as a newly started interval in the List.

### Calculate a rolling period in one backend read

Add a public `GET /api/dashboard/history/occupancy/average` read with required `days` (14 or 30) and `daySet` (all or weekdays) query parameters. Reject unsupported inputs as client errors. Resolve the start and end from the backend clock in the configured time zone. Return inclusive first and last local dates, time zone, catalog seat IDs and names, and average occupied seconds by local hour. Carry enough information to represent an hour with no eligible sample. Serve this through the existing Quarkus application alongside the current single-date and live routes.

Fetch the catalog and overlapping completed intervals in bulk. An interval completed after the end of the range can still overlap its last day, so select by overlap using its local end and reconstructed start. Split each interval into local date and hour buckets using the existing completed-history overlap convention and cap the occupied seconds within each seat, date, and hour before averaging. Initialize the denominator from the eligible calendar dates and clock hours so a quiet day still counts. Reuse the application-zone hour boundaries to omit a skipped hour and count a repeated hour once. Sum occupied seconds before dividing and round only when formatting the final values. Server-side aggregation gives every client the same date window and avoids fetching individual days from the browser.

### Apply period and hour controls to the shared chart model

Use a radio group for Last 14 days and Last 30 days, with Last 14 days as the default. Display the dates returned by the server directly under the Chart heading, including when a selection has no recorded occupancy. Provide two whole-hour selectors in Custom, with a final end option of 24:00. Use the same filtered hour series for Chart.js, inspection details, and accessible text. Percent remains the vertical unit. Derive occupied minutes from average occupied seconds and show both units in the same readout.

Load fresh data on period or day-set changes and when reopening the Chart. Refresh when a visible rolling period crosses application-local midnight and recheck on tab return. Apply changes to the hour window locally when the day set stays the same. Cancel superseded requests so their responses cannot overwrite a newer selection. The public Chart uses the average route. Map and List continue to receive live seat snapshots.

Save the selected period, hour preset, and last valid custom bounds together in `localStorage` under `smartseat.chartFilters`. Restore and validate the preferences before the first chart request. Keep the last valid custom bounds when another preset is active. The server continues to resolve the current dates for each request.

## Risks / Trade-offs

- The persisted history records completed occupancy. A past hour can gain recorded time after an ongoing session ends. Label the rolling metric as recorded occupancy and use committed history on each rolling read.
- Current sensor health tracks reception time in runtime memory. The average includes eligible days with zero recorded occupancy and cannot identify historical outages or seat installation dates.
- Historical timestamps store a local end and elapsed duration. Preserve the existing convention for allocating legacy intervals near daylight-saving changes. The denominator uses the actual local clock-hour labels.
- A School hours selection applies weekdays year-round, including weekday holidays. This keeps the filter independent of a school calendar.

## Migration Plan

Deploy the additive Quarkus read with the updated public page. Roll back by restoring the prior application build.
