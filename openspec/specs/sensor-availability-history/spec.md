# Sensor Availability History Specification

## Purpose

Defines how SmartSeat retains seven local days of sensor health observations so administrators can compare outages and distinguish them from gaps in monitoring.

## Requirements

### Requirement: Durable sensor health intervals
The system SHALL record changes of observed health by stable seat ID using backend UTC instants, independently of dashboard connections and occupancy. Consecutive observations of one state SHALL form a single interval. Previously recorded intervals SHALL survive backend restarts. Time without monitoring evidence, including compatibility-only assumed health before a valid envelope, SHALL be UNKNOWN.

#### Scenario: Silence and recovery
- **WHEN** accepted messages cease after an envelope and both configured thresholds pass before a new valid message arrives
- **THEN** the timeline contains ONLINE, STALE and OFFLINE in order followed by ONLINE at receipt
- **AND** repeated evidence of the same state creates no additional interval

#### Scenario: Monitoring interruption
- **WHEN** the backend restarts after an interruption
- **THEN** history beyond the last confirmed monitoring time remains UNKNOWN until new reliable evidence arrives
- **AND** earlier observed intervals remain available within retention

### Requirement: Seven local calendar days
The system SHALL make only today and the six preceding dates in the configured project zone available. It SHALL delete expired history daily shortly after local midnight and on startup, preserving only the retained portion of crossing intervals.

#### Scenario: Cleanup after missed midnight
- **WHEN** the backend starts on December 14 after missing cleanup
- **THEN** intervals ending at or before December 8 local midnight are removed and surviving earlier starts advance to that midnight
- **AND** repeating cleanup preserves the same retained history including open intervals

### Requirement: Daily history and summaries
The system SHALL return each configured seat's ordered, non-overlapping intervals covering elapsed time in the selected local day, with explicit UNKNOWN gaps. Online percentage SHALL equal ONLINE duration divided by the combined ONLINE, STALE and OFFLINE duration times 100. Offline and unknown durations SHALL be reported separately.

#### Scenario: Partial coverage
- **WHEN** elapsed time comprises 45 minutes online, 5 stale, 10 offline and 15 unknown
- **THEN** the result reports 75 percent online, 10 minutes offline and 15 minutes unknown

#### Scenario: No reliable observations
- **WHEN** the selected day predates recording or a seat has no known duration
- **THEN** online percentage is unavailable and offline duration is zero

#### Scenario: Local day boundaries
- **WHEN** an interval crosses local midnight on a daylight saving transition
- **THEN** each date includes only its own elapsed portion using actual local midnight boundaries even for 23 or 25 hour days
- **AND** no interval extends into the future

#### Scenario: Invalid selection
- **WHEN** an authorized client supplies a missing, malformed, future or expired date
- **THEN** the query returns HTTP 400 without history
