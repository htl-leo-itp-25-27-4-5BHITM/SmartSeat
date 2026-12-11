# History and Analytics Specification

## Purpose

Defines the completed occupancy history and the deterministic calculations used for per-seat summaries, daily counts, and hourly utilization.

## Requirements

### Requirement: Completed occupancy interval history
Each completed occupancy interval SHALL produce one history record containing the stable seat identifier, interval start, interval end, and non-negative duration.

#### Scenario: Timeout completes interval
- **WHEN** an occupied seat is released by inactivity timeout
- **THEN** exactly one history record is stored for the completed interval

#### Scenario: Rename after history exists
- **WHEN** a seat is renamed after history has been recorded
- **THEN** the existing history remains associated with the same stable seat identifier

### Requirement: Per-seat average duration
The system SHALL calculate a seat's average from completed occupancy durations and SHALL identify the measure as occupancy duration rather than waiting time.

#### Scenario: Multiple completed intervals
- **WHEN** a seat has multiple completed intervals
- **THEN** its average equals the sum of their durations divided by their count

#### Scenario: No completed intervals
- **WHEN** a seat has no completed intervals in scope
- **THEN** the system returns an explicit no-data result rather than an internal error or invented zero-duration observation

### Requirement: Daily history counts
The system SHALL return the number of completed occupancy intervals for each configured seat within a requested local calendar date.

#### Scenario: Valid date with no history
- **WHEN** a valid date contains no completed intervals
- **THEN** the result contains zero counts for the configured seats or an explicitly documented empty result, consistently across clients

#### Scenario: Invalid date
- **WHEN** a client supplies a date outside the accepted ISO `yyyy-MM-dd` format
- **THEN** the system rejects it as a client error without running the aggregation

### Requirement: Hourly utilization
The system SHALL calculate each seat's completed-history hourly utilization as the sum of overlap between its completed occupancy intervals and each local clock hour, capped at one hour of utilization per seat-hour. The existing per-date history and live occupancy snapshot reads SHALL remain available to API clients.

#### Scenario: Interval crosses an hour boundary
- **WHEN** an interval overlaps two clock hours
- **THEN** its duration is divided between the two corresponding hourly buckets

#### Scenario: Multiple intervals in one hour
- **WHEN** multiple non-overlapping intervals occur for one seat in the same hour
- **THEN** their overlap durations are summed rather than replacing one another

### Requirement: Catalog-derived analytics
Analytics SHALL derive seats from the catalog and SHALL not assume five seats, contiguous identifiers, or generated display names.

#### Scenario: Additional configured seat
- **WHEN** a new catalog seat has history
- **THEN** the seat is included in relevant analytics without a code change

### Requirement: Controlled synthetic history
Synthetic history generation SHALL be available only in an explicitly enabled development or test environment and SHALL require administrative authorization.

#### Scenario: Production request
- **WHEN** a client requests synthetic history generation in a production environment
- **THEN** the system rejects the request without creating history

#### Scenario: Invalid synthetic range
- **WHEN** an authorized development request has a minimum duration greater than or equal to its maximum
- **THEN** the system rejects the request without creating history

### Requirement: Consistent time zone
All date-based history queries and hourly calculations SHALL use one configured application time zone and SHALL document that zone in the external contract.

#### Scenario: Day boundary
- **WHEN** an interval ends near midnight
- **THEN** daily and hourly analytics assign it according to the configured application time zone

### Requirement: Understandable analytics presentation
The system SHALL present hourly utilization as a percentage from 0 through 100 and label the plot as the average recorded occupancy per hour.

#### Scenario: Display hourly utilization
- **WHEN** analytics for a rolling period are available
- **THEN** the chart labels its time axis, identifies utilization as a percentage, and associates every series with the catalog seat display name

#### Scenario: No analytics for date
- **WHEN** the selected period and time filter contain no recorded occupancy
- **THEN** the Chart shows an explicit no-data message with the selected dates

### Requirement: Hourly chart tooltips
The Chart SHALL show hourly values in a tooltip on the plot. A visitor can inspect an hour without hitting an exact data point.

#### Scenario: Inspect an hour on the plot
- **WHEN** a visitor points or taps near an hourly position on the plot
- **THEN** the tooltip shows the hour interval, percentage, and average occupied minutes for each plotted series with a value at that hour

#### Scenario: Change the chart filters
- **WHEN** a new period or hour filter takes effect and the selected range contains recorded occupancy
- **THEN** the tooltip uses the values for the hours in the updated plot

#### Scenario: No recorded occupancy in the selected range
- **WHEN** the selected period and hour filter contain no recorded occupancy
- **THEN** the Chart shows the explicit no-data message with the selected dates
- **AND** the plot is hidden

#### Scenario: Large differences between values
- **WHEN** one displayed value is substantially larger than another
- **THEN** both values remain discoverable and are not made unreachable by the larger visual mark

### Requirement: Responsive chart layout
The Chart plot, legend, and filters SHALL fit the available content width at supported desktop, laptop, and phone viewport sizes. Axes, series names, and controls SHALL remain readable and reachable without horizontal scrolling or a nested chart scrollbar.

#### Scenario: Narrow viewport
- **WHEN** a visitor opens the Chart on a phone-sized viewport with custom hour filters or long seat names
- **THEN** the controls and legend entries wrap as needed and the canvas stays within its chart card

#### Scenario: Short viewport and resize
- **WHEN** a visitor opens the Chart in a short desktop viewport or resizes an already visible Chart
- **THEN** the plot resizes with its card and keeps its labels and controls accessible
- **AND** the page can scroll vertically when the complete Chart needs more room

### Requirement: Current day by local clock hour
The public Chart SHALL offer a Today period that selects the current calendar date in the configured application time zone and displays that date. Its hourly values SHALL include completed occupancy and the elapsed portion of active intervals from that date, capped at one hour per seat and clock hour. The Chart SHALL refresh Today while visible and switch to the new date at the application's local midnight.

#### Scenario: View today's occupancy
- **WHEN** a visitor selects Today
- **THEN** the Chart shows hourly occupancy for the current application date, with future hours having no value

#### Scenario: Apply school hours on a weekend
- **WHEN** Today and School hours are selected on a Saturday or Sunday in the configured application time zone
- **THEN** the Chart shows the selected date and a no-data message

### Requirement: Rolling averages by local clock hour
The public Chart SHALL offer two rolling periods in the configured application time zone, the last 14 and 30 complete local calendar days. The last 14 days SHALL be the default. A rolling period SHALL end at the start of today. The Chart SHALL prominently display the inclusive first and last dates for the active period, including when no occupancy was recorded.

For each catalog seat and clock hour, the system SHALL average the eligible days' occupied time from completed history in that hour. It SHALL use the existing hourly overlap measure and daily one-hour cap. An eligible day with no recorded occupancy for that seat-hour contributes zero. A clock hour skipped by a daylight-saving transition contributes no sample on that day. A repeated clock hour contributes one capped sample. The Chart tooltip SHALL provide the same mean as utilization percent and as average occupied minutes per hour.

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
The public Chart SHALL offer All day, School hours, and a custom range of whole local clock hours. All day SHALL be the default and include all days and all 24 hour labels from 00:00 through 23:00. School hours SHALL include Monday through Friday and hour starts at or after 07:00 and before 22:00. A custom range SHALL include all calendar days and use an inclusive start and exclusive end within one local day. The Chart SHALL use the same selected hours for the plot and tooltip. It SHALL store and restore the active period, hour preset, and last valid custom bounds in browser-local storage when available.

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
