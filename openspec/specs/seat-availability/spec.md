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
The Map SHALL place a marker only when both of the seat's coordinates are finite numeric values from zero through one, inclusive. It SHALL provide a selectable text entry when either coordinate is invalid.

#### Scenario: Display free and occupied seats
- **WHEN** the current catalog contains seats in free and occupied states
- **THEN** the Map distinguishes those states and provides a textual state indicator in addition to marker color

#### Scenario: Display unknown state
- **WHEN** the system cannot establish a trustworthy current state for a configured seat
- **THEN** the public view identifies the seat as `UNKNOWN` rather than reporting it as free

#### Scenario: Display a seat before its first sensor report
- **WHEN** a configured seat has received no sensor reports and has no other trustworthy occupancy evidence
- **THEN** the Map displays `Unbekannt` and excludes the seat from the free-seat count

#### Scenario: Receive the first sensor report
- **GIVEN** a configured seat with no previously established availability and no unresolved occupancy interval
- **WHEN** the system accepts its first heartbeat or motion observation
- **THEN** the Map updates to `FREE` for a heartbeat or `OCCUPIED` for motion, and the known state is persisted

#### Scenario: Inspect a seat without a map position
- **WHEN** either map coordinate for a configured seat is missing or invalid
- **THEN** its floor panel presents a selectable text entry with the seat name and state
- **AND** the seat contributes to its floor count according to its state
- **AND** activating the entry opens its seat details

#### Scenario: Place a seat with a zero coordinate
- **WHEN** one map coordinate is zero and both coordinates are valid
- **THEN** the Map displays the seat at its configured position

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

### Requirement: Current occupancy duration for the selected seat
The system SHALL show the non-negative elapsed duration of the current occupancy interval in the selected seat's Map details, calculated from an unambiguous recorded interval start and the current time. It SHALL show the duration only for an occupied seat with a valid start and SHALL update it as time passes while the Map is visible.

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
- **WHEN** a selected occupied seat transitions to free
- **THEN** the public view stops displaying an active occupancy duration for that seat

### Requirement: Persistent seat selection on the Map
The Map SHALL select a single seat on pointer or keyboard activation. It SHALL expose the selected state visibly and programmatically for a marker or a text entry. A selected marker SHALL retain its occupancy color and have a visible white outline. The seat details SHALL show the selected seat.

#### Scenario: Activate a seat
- **WHEN** a visitor clicks, taps, or activates a seat with Enter or Space
- **THEN** the seat becomes selected and its details appear
- **AND** any previous seat selection is cleared

#### Scenario: Move pointer or keyboard focus
- **WHEN** a visitor moves the pointer or keyboard focus to a different seat without activating it
- **THEN** the selected seat and its details stay the same
- **AND** keyboard focus remains visible and distinguishable from selection

#### Scenario: Receive a live snapshot
- **WHEN** a new snapshot contains the selected seat's stable identifier
- **THEN** the selection remains on that seat and its map control and details reflect the new snapshot

#### Scenario: Selected seat leaves the catalog
- **WHEN** a new snapshot no longer contains the selected seat
- **THEN** the Map clears the selection and shows its initial seat details prompt

### Requirement: Public view navigation state
The system SHALL offer Map and Chart as the only public views and SHALL visibly and programmatically identify which view is active. The Map SHALL be the default view.

#### Scenario: Switch public view
- **WHEN** a user activates Map or Chart
- **THEN** only the selected view is presented as current and its navigation control is visually distinct from the other control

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
- **WHEN** a user activates a seat marker or text entry using the keyboard
- **THEN** the Map displays the seat name and state, along with the active duration when a valid occupancy interval is available

### Requirement: Location-specific QR entry
The system SHALL support QR-code URLs that open the public availability view with a configured location already selected.

#### Scenario: Valid location QR code
- **WHEN** a user follows a QR-code URL for a known location
- **THEN** the public view opens with that location filter applied

#### Scenario: Invalid location QR code
- **WHEN** a QR-code URL references an unknown location
- **THEN** the system shows the unfiltered availability view and explains that the requested location was not found

