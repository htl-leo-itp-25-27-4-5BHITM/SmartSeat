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
The system SHALL calculate each seat's completed-history hourly utilization as the sum of overlap between its completed occupancy intervals and each local clock hour, capped at one hour of utilization per seat-hour. Today's public Chart SHALL also include elapsed active occupancy as specified by Live hourly utilization for today.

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
The system SHALL present hourly utilization as a percentage from 0 through 100, identify the time and utilization units, and explain that the value represents occupied time within each seat-hour.

#### Scenario: Display hourly utilization
- **WHEN** analytics for a date are available
- **THEN** the chart labels its time axis, identifies utilization as a percentage, and associates every series with the catalog seat display name

#### Scenario: No analytics for date
- **WHEN** the selected date has no completed occupancy data and no active occupancy interval eligible to contribute to its live chart
- **THEN** the analytics view shows an explicit no-data message rather than a misleading zero-valued chart or an internal error

### Requirement: Accessible analytics values
Every value represented graphically SHALL also be obtainable without precise pointer hovering, and the presentation SHALL remain usable when series values differ substantially.

#### Scenario: Inspect an hour with pointer or keyboard
- **WHEN** a user focuses, activates, or points near an hourly position
- **THEN** the system exposes the hour and values for all applicable seat series at that position

#### Scenario: Request textual values
- **WHEN** a user accesses the analytics data without using the graphical canvas
- **THEN** the same seat, hour, and percentage values are available in a readable textual representation

#### Scenario: Large differences between values
- **WHEN** one displayed value is substantially larger than another
- **THEN** both values remain discoverable and are not made unreachable by the larger visual mark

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
