# Spec Delta

## ADDED Requirements

### Requirement: Rolling averages by local clock hour
The public Chart SHALL offer two periods in the configured application time zone, the last 14 and 30 complete local calendar days. The last 14 days SHALL be the default. A rolling period SHALL end at the start of today. The Chart SHALL prominently display the inclusive first and last dates for the active period, including when no occupancy was recorded.

For each catalog seat and clock hour, the system SHALL average the eligible days' occupied time from completed history in that hour. It SHALL use the existing hourly overlap measure and daily one-hour cap. An eligible day with no recorded occupancy for that seat-hour contributes zero. A clock hour skipped by a daylight-saving transition contributes no sample on that day. A repeated clock hour contributes one capped sample. The Chart SHALL provide the same mean as utilization percent and as average occupied minutes per hour through chart inspection and accessible textual values.

#### Scenario: Average the same hour across two weeks
- **WHEN** Last 14 days and All day are selected and a seat records 30 occupied minutes in the 09:00 hour on seven of the 14 days and zero on the other seven
- **THEN** the seat's 09:00 value represents an average of 15 occupied minutes, or 25 percent
- **AND** the 09:00 value covers the hour from 09:00 to 10:00

#### Scenario: Use the last 30 complete days
- **WHEN** Last 30 days is selected
- **THEN** the date range begins 30 local calendar days before today and ends yesterday
- **AND** an interval that has completed and crosses either edge contributes only its overlap with eligible hours inside the range
- **AND** an interval still in progress contributes after its completed history is saved

#### Scenario: Change the period
- **WHEN** a visitor switches from Last 14 days to Last 30 days
- **THEN** the selected control and displayed date range identify the new period

#### Scenario: Clock change within the period
- **WHEN** the range includes a skipped or repeated local hour
- **THEN** the skipped hour is omitted from its denominator on that date and the repeated hour counts as one sample with the existing one-hour cap

### Requirement: Chart time filters
The public Chart SHALL offer All day, School hours, and a custom range of whole local clock hours. All day SHALL be the default and include all days and all 24 hour labels from 00:00 through 23:00. School hours SHALL include Monday through Friday and hour starts at or after 07:00 and before 22:00. A custom range SHALL include all calendar days and use an inclusive start and exclusive end within one local day. The Chart SHALL use the same selected hours for the plot, chart inspection, and accessible text. It SHALL store and restore the active period, hour preset, and last valid custom bounds in browser-local storage when available.

#### Scenario: School-hours average
- **WHEN** Last 14 days and School hours are selected
- **THEN** the Chart shows hourly buckets from 07:00–08:00 through 21:00–22:00
- **AND** Saturdays and Sundays contribute neither occupied time nor samples to the average

#### Scenario: Custom hours
- **WHEN** a visitor selects a custom range from 09:00 until 12:00
- **THEN** the Chart exposes the 09:00, 10:00, and 11:00 buckets for all calendar days in scope
- **AND** an end at 24:00 includes the 23:00 bucket

#### Scenario: Invalid custom hours
- **WHEN** the custom end is at or before the start
- **THEN** the Chart displays a validation message and retains the prior valid selection

#### Scenario: Restore filters after reload
- **WHEN** a visitor changes the period or hour filter and reloads the page
- **THEN** opening the Chart restores the saved period and preset and uses them for the first chart request
- **AND** the last valid custom bounds remain available when the visitor selects Custom

#### Scenario: Unavailable saved filters
- **WHEN** stored settings are unreadable or contain an invalid selection
- **THEN** the Chart uses defaults for the unavailable selections and its controls remain usable

## MODIFIED Requirements

### Requirement: Hourly utilization
The system SHALL calculate each seat's completed-history hourly utilization as the sum of overlap between its completed occupancy intervals and each local clock hour, capped at one hour of utilization per seat-hour. The existing per-date history and live occupancy snapshot reads SHALL remain available to API clients.

#### Scenario: Interval crosses an hour boundary
- **WHEN** an interval overlaps two clock hours
- **THEN** its duration is divided between the two corresponding hourly buckets

#### Scenario: Multiple intervals in one hour
- **WHEN** multiple non-overlapping intervals occur for one seat in the same hour
- **THEN** their overlap durations are summed rather than replacing one another

### Requirement: Understandable analytics presentation
The system SHALL present hourly utilization as a percentage from 0 through 100 and label the plot as the average recorded occupancy per hour.

#### Scenario: Display hourly utilization
- **WHEN** analytics for a rolling period are available
- **THEN** the chart labels its time axis, identifies utilization as a percentage, and associates every series with the catalog seat display name

#### Scenario: No analytics for date
- **WHEN** the selected period and time filter contain no recorded occupancy
- **THEN** the Chart shows an explicit no-data message with the selected dates

## REMOVED Requirements

### Requirement: Live hourly utilization for today
**Reason**: The public Chart offers the two rolling periods.
**Migration**: Use the live occupancy snapshot API for today's data and the public List for current seat duration.

### Requirement: Live chart synchronization status
**Reason**: The public rolling Chart reads saved occupancy history.
**Migration**: The Chart reports loading, empty, and error states for its selected period.
