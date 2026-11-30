# History and Analytics Spec Delta

## ADDED Requirements

### Requirement: Live hourly utilization for today
The public Chart SHALL include the elapsed portion of active occupancy intervals alongside completed intervals when the selected date is today in the configured application time zone. It SHALL use each seat's recorded occupancy start and include only elapsed time up to the current estimate of server time. The combined value SHALL use the existing one-hour denominator and 100 percent cap for each seat-hour. While today's Chart is visible and synchronized, it SHALL update graphical and accessible values from the same data approximately every five seconds using data already available in the browser.

#### Scenario: Today's first session is in progress
- **WHEN** a seat with zero completed occupancy in the 14:00 hour becomes occupied at 14:10 and remains occupied at 14:25 in the application time zone
- **THEN** the displayed 14:00 utilization reaches 25 percent on the corresponding update, including when the date has no completed history

#### Scenario: Occupancy crosses an hour or date boundary
- **WHEN** an active interval overlaps more than one local hour or starts before the selected day
- **THEN** only time within today's boundaries contributes and each occupied portion is assigned to its corresponding local hour

#### Scenario: Timer runs without an occupancy change
- **WHEN** the chart's five-second update runs or a seat snapshot changes only sensor health data
- **THEN** the update triggers zero REST requests for chart data

#### Scenario: Session completes with the chart open
- **WHEN** an active session ends and its history is saved
- **THEN** the chart retains its last rendered values until it can replace the provisional contribution with saved history in one update
- **AND** the completed interval contributes once to the resulting value

#### Scenario: User selects a historical date
- **WHEN** the selected date is earlier than today in the application time zone
- **THEN** the chart shows completed intervals for that date and the live timer does not change the displayed values

#### Scenario: Today's chart remains open through midnight
- **WHEN** the application time zone enters a new local day while the user is viewing today's live chart
- **THEN** the chart follows the new date and includes only the portion of an ongoing interval that falls in the new day

### Requirement: Live chart synchronization status
The public Chart SHALL show a textual Live status for today once it has a current seat connection and synchronized data. If the connection is interrupted or resynchronization fails, the chart SHALL report that live updates are paused and SHALL retain the last rendered values for the selected date if available. Live updates SHALL resume after a fresh seat snapshot and synchronized analytics data are available.

#### Scenario: Connection interruption and recovery
- **WHEN** the seat connection drops while today's chart is live and a session ends during the interruption
- **THEN** the chart retains its last displayed values with a paused status and stops advancing active time
- **AND** it resumes from current data after reconnecting, including the newly completed interval exactly once

## MODIFIED Requirements

### Requirement: Hourly utilization
The system SHALL calculate each seat's completed-history hourly utilization as the sum of overlap between its completed occupancy intervals and each local clock hour, capped at one hour of utilization per seat-hour. Today's public Chart SHALL also include elapsed active occupancy as specified by Live hourly utilization for today.

#### Scenario: Interval crosses an hour boundary
- **WHEN** an interval overlaps two clock hours
- **THEN** its duration is divided between the two corresponding hourly buckets

#### Scenario: Multiple intervals in one hour
- **WHEN** multiple non-overlapping intervals occur for one seat in the same hour
- **THEN** their overlap durations are summed rather than replacing one another

### Requirement: Understandable analytics presentation
The system SHALL present hourly utilization as a percentage from 0 through 100, identify the time and utilization units, and explain that the value represents occupied time within each seat-hour.

#### Scenario: Display hourly utilization
- **WHEN** analytics for a date are available
- **THEN** the chart labels its time axis, identifies utilization as a percentage, and associates every series with the catalog seat display name

#### Scenario: No analytics for date
- **WHEN** the selected date has no completed occupancy data and no active occupancy interval eligible to contribute to its live chart
- **THEN** the analytics view shows an explicit no-data message rather than a misleading zero-valued chart or an internal error
