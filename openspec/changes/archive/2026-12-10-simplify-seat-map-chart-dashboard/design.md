# Design

## Context

The public page rebuilds its floor maps from WebSocket snapshots and already tracks a selected seat ID for the details panel. Hover and focus currently assign that ID. The chart uses a responsive Chart.js canvas with a fixed minimum height and renders all textual hour values in a disclosure. The dashboard mixes single-row cards with cards that span two rows.

## Goals / Non-Goals

- Implement the interaction and layout changes in the static frontend served by Quarkus. Reuse the current seat catalog, live snapshots, chart model and filters, and dashboard data sources.
- Keep synthetic history generation available to development tooling through the existing API. The dashboard cleanup covers its form, event handlers, and styling.

## Decisions

### Map selection follows the stable seat ID

Use the existing `selectedSeatId` to drive both the visible selection and details. A native button's activation selects a marker or a text entry for an unplaced seat. In the shared floor grouping, validate each coordinate before placing a marker. Accept finite numbers in [0, 1], including zero, and retain support for nonblank strings that convert to those numbers. Send seats with either coordinate missing, blank, or invalid to the textual fallback on their floor and include them in its counts. Give both control types a visible selected state and `aria-pressed` state. Enlarge the selected marker and use a white outline around its occupancy fill. Give keyboard focus its own visible treatment.

Separate selection from rendering. Reapply the selection to rebuilt seat controls and restore keyboard focus by seat ID if the focused seat is still present. Clear stale details when a selected seat disappears from the catalog. Update the elapsed text in place while the Map is visible and display it only when the selected seat is occupied and has a valid absolute start. Remove the List markup, styling, and rendering paths. Keep the shared seat fingerprint helper for the dashboard's leaderboard refresh logic.

### The chart fits its card and exposes one hour at a time

Give the canvas a dedicated positioned sizing container that can shrink to the available grid or flex width. Use a responsive height that accounts for short viewports, and allow page scrolling when wrapped filters or the text readout need more room. Let Chart.js adapt axis tick density to the available width while preserving every hour in the dataset. Check the canvas, labels, and filters at narrow widths directly. Hiding page overflow alone can conceal clipped controls or axes.

Put a labeled `Stunde prüfen` select and a one-hour readout alongside the plot. Populate both from the same filtered model used by the chart and format the percentage and average occupied minutes with the existing formatter. Keep the inspected hour in page state independently of the select and retain it while a period or day-set request is pending. When the latest results are ready, select that hour if it is still in the filtered plot or select the first filtered hour. When the filtered range has no recorded occupancy, clear the picker and its selection and show the existing no-data message with the selected dates. In a populated plot, format a zero value as zero and a null value as `Keine Stichprobe`. Render the text independently of canvas availability.

### The dashboard aligns the two columns

Place seat management above inactivity duration on the left. Place sensor status above the leaderboard on the wider right column. Share the row tracks so each pair of panels aligns at the top and bottom. Distribute spare panel height across the seat tiles and sensor rows. Sort the seat tiles by ascending stable seat identifier. In the two-across seat grid, keep an unpaired tile in the left cell of the last row. Open the editor within the selected tile's grid cell and let the input and actions share its height. Keep the tile button in layout while editing so its size is preserved. Use a native button to open each seat editor and focus the name input on activation. Update seat rows by stable seat ID so snapshots can refresh the catalog without replacing the open editor, its draft, or its focused control while the seat remains in the catalog.

Lay out the seat, leaderboard, and sensor lists in the normal page flow. Reserve space for five standard leaderboard rows from the initial render, with an empty message while the list has no entries. Keep every row rendered, allow long names to wrap, and use the document scrollbar when the panels exceed the viewport. Keep the list bodies mounted across live updates. At the single-column breakpoint, show seat management, inactivity duration, sensor status, and leaderboard in document order.

Remove the generator markup and its frontend submit handler, date initialization, and seat-option updates. The login restore path, rename response, and WebSocket snapshot handler all reference generator fields today, so clean up those call sites together.

## Risks / Trade-offs

- A live snapshot can replace the focused marker. Restore focus only when it was already inside the map controls and the corresponding seat still exists. Keep focus movement independent of selection.
- A long seat name or wrapped legend can reduce chart space on a narrow screen. Use responsive tick density and wrapping, and verify with long names and all 24 hourly buckets.
- Larger catalogs make the dashboard page longer. Keep rows compact and make their full content reachable through page scrolling.

## Migration Plan

Deploy the updated templates and static assets together in the Quarkus release. Rollback uses the prior application build.
