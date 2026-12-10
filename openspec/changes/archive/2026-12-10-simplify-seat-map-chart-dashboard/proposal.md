# Proposal

## Why

The floor maps already provide the public seat overview, and moving the pointer across them can change the seat shown in the details panel. The chart can outgrow its available space, and the dashboard's generator occupies space that could go to the remaining controls.

## What Changes

- **BREAKING** Remove the public List view and its navigation button. Keep Map and Chart as the public views and give seats with missing or invalid map coordinates a selectable text entry on their floor.
- Select a seat on click, tap, or keyboard activation. Keep a visible outline and the seat details in sync through live updates.
- Fit the chart and its controls to the available space. Replace the `Stundenwerte anzeigen` disclosure with a compact hour picker and a readable summary. Keep the inspected hour across filter changes when it remains available and show the selected dates when there is no recorded occupancy.
- Remove the `Daten Generator` card and its dashboard controls. The development history API remains available for existing tooling.
- Arrange the remaining dashboard panels in two columns with matching top and bottom edges. Give sensor status the wider right column above the leaderboard. Let the panels expand with their content and stack them on phones. Make seat renaming operable by keyboard and preserve in-progress edits through live updates.

## Capabilities

### New Capabilities

### Modified Capabilities

- `seat-availability` covers Map and Chart navigation, persistent activation-based selection, and seat details in the Map view.
- `history-and-analytics` covers responsive chart sizing and access to exact values for a single hour at a time.
- `administration-and-access-control` covers the dashboard card layout and removal of the generator controls.

## Impact

- Update the public and dashboard HTML, JavaScript, and CSS served by Quarkus, plus the dashboard layout fixture.
- Existing seat catalog data, WebSocket messages, chart calculations, and API routes support the proposed interface.
