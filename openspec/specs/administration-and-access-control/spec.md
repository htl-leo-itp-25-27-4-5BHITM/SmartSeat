# Administration and Access Control Specification

## Purpose

Defines authenticated administrative access and protects every operation that changes SmartSeat catalog, state, configuration, or development data.

## Requirements

### Requirement: Administrator authentication
The system SHALL verify an administrator's submitted username and password and SHALL establish a server-recognized authenticated session only after successful verification.

#### Scenario: Valid credentials
- **WHEN** an administrator submits valid credentials
- **THEN** the system establishes an authenticated session without returning the stored password representation

#### Scenario: Invalid credentials
- **WHEN** a submitted username is unknown or its password is invalid
- **THEN** the system returns an indistinguishable authentication failure and does not establish a session

### Requirement: Server-side authorization
The system SHALL enforce authorization on the server for every operation that changes seats, authoritative state, inactivity duration, accounts, or synthetic history.

#### Scenario: Unauthenticated modification
- **WHEN** an unauthenticated client calls a protected modification endpoint directly
- **THEN** the system rejects the request without changing data

#### Scenario: Authenticated modification
- **WHEN** an authenticated administrator submits a valid protected operation
- **THEN** the system performs the operation and returns its observable result

### Requirement: Session termination
Administrative sessions SHALL expire after the configured session lifetime and SHALL be explicitly terminable through logout.

#### Scenario: Logout
- **WHEN** an administrator logs out
- **THEN** the server invalidates the session and later protected requests using it are rejected

#### Scenario: Session expiry
- **WHEN** the configured session lifetime elapses
- **THEN** the server requires the administrator to authenticate again before performing protected operations

### Requirement: Credential protection
The system SHALL store passwords using an adaptive one-way password hash and SHALL not include passwords, password hashes, or broker credentials in API responses or ordinary logs.

#### Scenario: Inspect account response
- **WHEN** an account-related response or log entry is produced
- **THEN** it contains no plaintext password, password hash, or reusable secret

### Requirement: Inactivity duration administration
An authenticated administrator SHALL be able to read and change the inactivity duration, the administrative interface SHALL identify the value as seconds, and the system SHALL accept only whole-second values greater than ten.

#### Scenario: Display duration value
- **WHEN** an authenticated administrator views the inactivity-duration control
- **THEN** the interface identifies the value and accepted input unit as seconds

#### Scenario: Valid duration update
- **WHEN** an administrator submits a whole-second duration greater than ten
- **THEN** the new duration is persisted and used for subsequent timeout evaluations

#### Scenario: Invalid duration update
- **WHEN** an administrator submits a duration of ten seconds or less or a non-integer value
- **THEN** the system rejects the request and preserves the existing duration

### Requirement: Responsive administrative workspace
The dashboard SHALL keep all authorized controls and results readable and usable on desktop, laptop and phone. Seat management, inactivity duration, and the unified availability panel SHALL share consistent card headings, padding and spacing. It SHALL omit synthetic history controls.
Seat renaming SHALL be operable with a keyboard and SHALL preserve the open editor, draft, and focus across live updates while the seat remains in the catalog.

#### Scenario: Wide viewport
- **WHEN** the dashboard is open on a wide viewport
- **THEN** seat management sits above inactivity duration in the left column, and Sensorverfügbarkeit occupies the full wider right column without a separate Sensorstatus card or leaderboard
- **AND** the panel aligns with the top of seat management and the bottom of inactivity duration
- **AND** seat tiles and availability rows distribute spare height within their panels

#### Scenario: Seat management order
- **WHEN** an administrator opens seat management or renames a seat
- **THEN** the seat tiles are ordered by ascending stable seat identifier
- **AND** renaming a seat preserves its position in that order

#### Scenario: An odd number of seats in a two-across grid
- **WHEN** the seat grid has two tile columns and an odd number of seats
- **THEN** the last seat sits in the left cell and the right cell stays empty

#### Scenario: Medium viewport
- **WHEN** a medium viewport still has enough width for two usable columns
- **THEN** the unified panel spans both left cards and the two columns keep equal total heights, and their inputs and buttons remain readable and operable

#### Scenario: Narrow viewport
- **WHEN** a dashboard viewport is too narrow for two usable columns
- **THEN** the cards stack in a single column and grow to fit their content
- **AND** the page can scroll to every control

#### Scenario: Leaderboard exceeds available height
- **WHEN** the availability panel has more sensors than fit vertically
- **THEN** the panel grows and page scrolling reaches every row without nested scrolling

#### Scenario: Leaderboard has no entries yet
- **WHEN** the dashboard opens without recorded sensor observations
- **THEN** the availability panel shows UNKNOWN for elapsed time per configured seat and an empty message if no seats exist

#### Scenario: A seat or sensor list exceeds available height
- **WHEN** seat or sensor entries require more space than fits on screen
- **THEN** the corresponding panel grows to include every entry, and the page can scroll to the final entries
- **AND** each panel and list has no scrollbar of its own

#### Scenario: Rename a seat during live updates
- **WHEN** an administrator opens a seat editor with the keyboard and a live snapshot arrives while that seat still belongs to the catalog
- **THEN** the editor stays open with the administrator's draft and keyboard focus intact
- **AND** the administrator can save or cancel the rename with the keyboard

#### Scenario: Open a seat editor
- **WHEN** an administrator activates a seat tile
- **THEN** its editor occupies the same tile position and neighboring tiles stay in their columns
- **AND** the input and action buttons share the height of the tile

#### Scenario: Administrator opens the dashboard
- **WHEN** an administrator opens the workspace
- **THEN** the dashboard offers no `Daten Generator` card or control to generate synthetic history

#### Scenario: Standard five-seat workspace at default zoom
- **WHEN** five short seat names and their timelines are shown at 100% zoom in a 1366 by 768 or 1280 by 720 CSS pixel viewport
- **THEN** the dashboard's bottom padding equals its side padding and both columns end at the same height
- **AND** the header, five tiles, inactivity form and all timelines fit without page scrolling or clipping
- **AND** the shorter tiles leave additional vertical space between the duration input, hint and save button
- **AND** opening a rename editor keeps its controls visible within the tile

### Requirement: Administrative audit information
The system SHALL record the time, authenticated administrator identity, target, and result of each state correction or configuration change.

#### Scenario: Configuration change succeeds
- **WHEN** an administrator changes a seat name or inactivity duration
- **THEN** an audit record identifies who changed which value and when

### Requirement: Administrative sensor-health presentation
The dashboard SHALL show each configured sensor's seat name, current textual state (`UNKNOWN`, `ONLINE`, `STALE` or `OFFLINE`) and human-readable last-seen age when available in its availability row. It SHALL update without a reload, remain usable at supported viewport sizes and SHALL NOT rely on color alone. It SHALL preserve existing login and access behavior without adding server sessions or WebSocket authorization.

#### Scenario: Administrator opens dashboard
- **WHEN** an administrator passes the dashboard's unchanged existing client login and opens the administrative workspace
- **THEN** each configured seat has one availability row with a clearly labeled current textual state and last-seen age when available

#### Scenario: Sensor becomes unreachable
- **WHEN** a displayed sensor transitions from `ONLINE` through `STALE` to `OFFLINE`
- **THEN** the dashboard updates its textual state and last-seen age without requiring a page reload

#### Scenario: Sensor recovers
- **WHEN** a valid message restores an unreachable sensor to `ONLINE`
- **THEN** the dashboard promptly reflects the recovered state and current last-seen information

#### Scenario: Compatibility-enabled startup
- **WHEN** legacy compatibility is enabled and a configured sensor has not sent an envelope during the current backend process
- **THEN** the dashboard shows it as textual `ONLINE` with a green indicator even when no message or last-seen timestamp is available

#### Scenario: Compatibility-disabled sensor has never reported
- **WHEN** legacy compatibility is disabled and a configured sensor has no accepted message history
- **THEN** the dashboard identifies it as `UNKNOWN` instead of claiming that it is online or unplugged

#### Scenario: Narrow viewport
- **WHEN** an administrator views sensor health on a phone-sized viewport
- **THEN** every sensor's name, state, and available last-seen information remains readable and reachable

### Requirement: Daily availability panel
The dashboard SHALL show a shared local time axis and one labeled horizontal timeline per seat without interval dropdowns. It SHALL offer seven selectable dates, show online percentage, offline and unknown duration, and distinguish ONLINE, STALE, OFFLINE and UNKNOWN with a legend and accessible text.

#### Scenario: Inspect an interruption
- **WHEN** an administrator opens the dashboard and selects an interval by pointer, keyboard or touch
- **THEN** today is initially selected and the details identify the seat, status, local start, end and duration
- **AND** future time remains blank and unavailable percentages display a dash

#### Scenario: Live and historical views
- **WHEN** live health changes or the socket reconnects
- **THEN** today's view refreshes without a page reload and a selected past day stays selected while available
- **AND** at local midnight the date choices roll forward and a viewer following today or viewing an expired date moves to the new today

#### Scenario: Failed history request
- **WHEN** loading the selected day fails
- **THEN** available live readings remain visible and the panel shows a retry option without presenting another day's data or implying a sensor outage

#### Scenario: Compare a past day with current health
- **WHEN** an administrator selects a past day and a sensor recovers
- **THEN** the same seat's live label and age update while its selected date, recorded intervals and daily totals remain unchanged

#### Scenario: Dashboard connection interrupted
- **WHEN** the live feed disconnects while a day is displayed
- **THEN** the panel indicates the connection loss and identifies any retained live readings as outdated without marking sensors offline
- **AND** a fresh snapshot restores current readings without changing the selected day

#### Scenario: Inspect intervals directly
- **WHEN** an administrator points to or taps a recorded segment, or focuses the timeline and navigates its intervals with the keyboard
- **THEN** the dashboard displays the seat, state, local start, local end and duration on demand without shifting the layout
- **AND** every recorded interval is keyboard reachable, including intervals too short to target precisely
- **AND** future time offers no interval details

#### Scenario: Refresh and dismiss interval details
- **WHEN** a live refresh retains the selected interval on the same day
- **THEN** the selection and timeline focus are preserved
- **AND** changing day clears the prior details and Escape dismisses open details without moving focus away from the timeline

### Requirement: Protected availability history
The server SHALL require an authenticated administrator session for every daily history read.

#### Scenario: Direct request
- **WHEN** a caller supplies only a client-side login flag or an expired session
- **THEN** the server denies the request without disclosing history
