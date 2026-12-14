# Design

## Context

The dashboard uses two subgrid rows. The current workspace spec pairs the timeline height with inactivity duration. That pairing must end for the timeline to span both rows. The live feed and daily history arrive independently, and availability.js currently clears all rows on a date switch or failed request.

## Goals / Non-Goals

Keep one accessible row per seat through independent updates. Preserve interval selection and keyboard focus. Leave the left controls, session handling, health thresholds and history calculations unchanged.

## Decisions

1. Span both grid tracks with the availability section. Let the row container grow and share free space among content-sized rows. Reset the span when cards stack. Fixed viewport heights could clip long labels and large catalogs.
2. Let availability.js own the combined rows. Keep the latest snapshot indexed by stable seat ID and reconcile it with the selected day's data by ID. Names can change and array positions can differ. Use the first available source to show rows, with a pending label for missing live data. Clear only date-specific content during date changes or errors. Keep request guards against late responses.
3. Reuse state and age formatting under a visible “Jetzt” label. Update live fields on every snapshot and age text on the existing timer. Keep timestamp changes out of the history refresh fingerprint to avoid fetching history for each heartbeat. Rebuilding rows every second would disrupt keyboard interaction.
4. Move the connection indicator into the panel heading. On disconnect flag retained readings as outdated until a fresh snapshot arrives. Remove the separate list and its aggregate count. Keep daily totals attached to the selected date.

## Risks / Trade-offs

- Live ONLINE can coexist with recorded UNKNOWN in compatibility mode. Separate the live label from the dated axis and never fill historical gaps from the snapshot.
- History retries can interrupt interval selection. Preserve the existing focus restoration for same-day refreshes and keep retry reachable independently of the live feed.
- Long seat names can compress timelines. Allow label wrapping above the shared time scale and verify the large-catalog fixture on phones.
