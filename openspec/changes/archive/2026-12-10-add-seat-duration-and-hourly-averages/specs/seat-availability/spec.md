# Spec Delta

## MODIFIED Requirements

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
