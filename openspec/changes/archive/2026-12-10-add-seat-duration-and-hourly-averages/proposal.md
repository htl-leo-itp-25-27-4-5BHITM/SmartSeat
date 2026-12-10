# Proposal

## Why

Visitors currently open a seat's details to see how long it has been occupied. The Chart shows one day at a time, which makes it hard to see how busy a seat typically is at a given hour.

## What Changes

- Show the elapsed occupancy duration directly on each occupied row in the public List and update it while the seat remains occupied.
- Show per-seat hourly averages for two periods in the public Chart, the last 14 or 30 complete local calendar days. Make the active period and its exact start and end dates prominent.
- Offer all-day, school-hours, and custom-hour filters. School hours cover Monday through Friday from 07:00 until 22:00 and exclude Saturdays and Sundays from the average.
- Restore the selected period, hour filter, and last valid custom hours from browser storage after reload.
- Keep utilization in percent and expose the corresponding average occupied minutes per hour in the chart details and accessible values. Label the historical measure as recorded occupancy.

## Capabilities

### New Capabilities

### Modified Capabilities

- `seat-availability` adds elapsed occupancy duration directly to public List rows.
- `history-and-analytics` adds rolling hourly averages and filters to the public Chart.

## Impact

- Public List rendering, Chart controls, chart details, and accessible text in the Quarkus web application.
- Quarkus history aggregation and an additive read endpoint for rolling hourly averages. Existing history and live endpoints continue serving their current consumers.
