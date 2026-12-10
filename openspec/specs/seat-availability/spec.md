# Seat Availability Specification

## Purpose

Defines how people discover current learning-seat availability without authentication and how the view remains accurate as occupancy changes.

## Requirements

### Requirement: Public availability access
The system SHALL allow a user to view seat availability without signing in.

#### Scenario: Open availability view
- **WHEN** a user opens the SmartSeat public entry point
- **THEN** the system displays the current seat-availability view without requesting credentials

#### Scenario: Administrative functions remain separate
- **WHEN** an unauthenticated user uses the public availability view
- **THEN** the system does not expose controls that modify seats, configuration, accounts, or history

### Requirement: Seat availability presentation
The system SHALL present each configured seat with its stable identifier, display name, floor, wing, and canonical state of `FREE`, `OCCUPIED`, or `UNKNOWN`.

#### Scenario: Display free and occupied seats
- **WHEN** the current catalog contains seats in free and occupied states
- **THEN** the map and list distinguish those states consistently and provide a textual state indicator in addition to color

#### Scenario: Display unknown state
- **WHEN** the system cannot establish a trustworthy current state for a configured seat
- **THEN** the public view identifies the seat as `UNKNOWN` rather than reporting it as free

### Requirement: Location filtering and counts
The system SHALL present every configured floor in a separately labeled map in the default public map view, SHALL allow a location-specific entry point to focus the requested location, and SHALL calculate each displayed free-seat count from the same seat dataset shown for that location.

#### Scenario: Default multi-floor overview
- **WHEN** a user opens the default public map view and the catalog contains seats on `1.OG` and `2.OG`
- **THEN** the system shows labeled maps for `1.OG` and `2.OG` simultaneously with the seats and free-seat count belonging to each floor

#### Scenario: Filter by floor
- **WHEN** a user or location-specific entry point focuses a configured floor
- **THEN** the interface emphasizes that floor and its count while preserving access to the complete multi-floor overview

#### Scenario: Location-specific focus
- **WHEN** a user opens the availability view through a valid location-specific entry point
- **THEN** the requested location is focused without mislabeling or removing the other configured location data

#### Scenario: Location has no seats
- **WHEN** a configured floor has no seats
- **THEN** its labeled map shows an empty state and a free-seat count of zero without reporting an error

### Requirement: Live availability updates
The system SHALL deliver a complete current seat snapshot when a realtime connection is established and SHALL publish subsequent state or catalog changes to connected clients.

#### Scenario: Realtime state change
- **WHEN** an occupied seat becomes free or a free seat becomes occupied
- **THEN** connected public views update that seat without requiring a page reload

#### Scenario: Reconnect after interruption
- **WHEN** a client restores a lost realtime connection
- **THEN** the system sends a fresh complete snapshot before applying later incremental changes

### Requirement: Current occupancy duration
The system SHALL show the non-negative elapsed duration of the current occupancy interval for an occupied seat, calculated from an unambiguous recorded interval start and the current time, and SHALL omit that duration for free or unknown seats. The public List SHALL show the duration directly in the occupied seat's row and SHALL update it while the List is visible.

#### Scenario: Newly occupied seat
- **WHEN** a free seat becomes occupied and a user inspects it immediately
- **THEN** the displayed duration begins near zero and does not include a client/server timezone offset

#### Scenario: Occupied seat duration
- **WHEN** a user inspects a seat with an active occupancy interval
- **THEN** the displayed non-negative elapsed duration is derived from the recorded absolute interval start and the current instant

#### Scenario: Repeated occupancy update
- **WHEN** another occupancy observation is accepted for an already occupied seat
- **THEN** the displayed duration continues from the original interval start instead of restarting

#### Scenario: Seat becomes free
- **WHEN** an occupied seat transitions to free
- **THEN** the public view stops displaying an active occupancy duration for that seat

#### Scenario: Scan the public List
- **WHEN** a visitor opens the List with occupied, free, and unknown seats
- **THEN** each occupied row with a recorded start displays its advancing duration without opening seat details
- **AND** free and unknown rows omit the duration

#### Scenario: Seat state changes while the List is visible
- **WHEN** a live seat update sets or clears a seat's active occupancy interval
- **THEN** the row starts showing the corresponding duration for a valid occupied interval or removes it when the seat is no longer occupied

### Requirement: Public view navigation state
The system SHALL keep the Map, List, and Chart views available and SHALL visibly and programmatically identify which view is active.

#### Scenario: Switch public view
- **WHEN** a user activates Map, List, or Chart
- **THEN** only the selected view is presented as current and its navigation control is visually distinct from the other controls

#### Scenario: Keyboard navigation
- **WHEN** a keyboard user moves through and activates the public navigation controls
- **THEN** focus remains visible and the active view can be determined without relying only on color

### Requirement: Responsive multi-floor presentation
The public availability interface SHALL keep floor labels, seat states, counts, navigation, and seat details readable and reachable across supported viewport sizes.

#### Scenario: Wide viewport
- **WHEN** the viewport has sufficient horizontal space
- **THEN** the `1.OG` map is presented to the left of the `2.OG` map

#### Scenario: Narrow viewport
- **WHEN** the two maps cannot retain their minimum readable size side by side
- **THEN** the maps stack vertically without clipping content or requiring horizontal page scrolling

#### Scenario: Seat details without hover
- **WHEN** a user cannot or does not use pointer hover
- **THEN** the seat name, state, and active duration remain available through focus, activation, or equivalent visible text

### Requirement: Location-specific QR entry
The system SHALL support QR-code URLs that open the public availability view with a configured location already selected.

#### Scenario: Valid location QR code
- **WHEN** a user follows a QR-code URL for a known location
- **THEN** the public view opens with that location filter applied

#### Scenario: Invalid location QR code
- **WHEN** a QR-code URL references an unknown location
- **THEN** the system shows the unfiltered availability view and explains that the requested location was not found

