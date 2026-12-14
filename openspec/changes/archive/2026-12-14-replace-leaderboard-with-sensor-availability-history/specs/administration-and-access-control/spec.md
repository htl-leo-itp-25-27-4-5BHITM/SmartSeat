## MODIFIED Requirements

### Requirement: Responsive administrative workspace
The dashboard SHALL keep all authorized controls and results readable and usable on desktop, laptop and phone. Seat management, inactivity duration, availability timeline and sensor status SHALL share consistent card headings, padding and spacing. It SHALL omit synthetic history controls.
Seat renaming SHALL be operable with a keyboard and SHALL preserve the open editor, draft, and focus across live updates while the seat remains in the catalog.

#### Scenario: Wide viewport
- **WHEN** the dashboard is open on a wide viewport
- **THEN** seat management sits above inactivity duration in the left column, and sensor status sits above the availability timeline in the wider right column
- **AND** the two columns share top and bottom edges, and each card has space for its controls or list
- **AND** inactivity duration and the availability timeline have the same height
- **AND** the seat tiles and sensor rows distribute the available height within their panels

#### Scenario: Seat management order
- **WHEN** an administrator opens seat management or renames a seat
- **THEN** the seat tiles are ordered by ascending stable seat identifier
- **AND** renaming a seat preserves its position in that order

#### Scenario: An odd number of seats in a two-across grid
- **WHEN** the seat grid has two tile columns and an odd number of seats
- **THEN** the last seat sits in the left cell and the right cell stays empty

#### Scenario: Medium viewport
- **WHEN** a medium viewport still has enough width for two usable columns
- **THEN** the two columns keep equal total heights, and their inputs and buttons remain readable and operable

#### Scenario: Narrow viewport
- **WHEN** a dashboard viewport is too narrow for two usable columns
- **THEN** the cards stack in a single column and grow to fit their content
- **AND** the page can scroll to every control

#### Scenario: Leaderboard exceeds available height
- **WHEN** the timeline replacing the leaderboard has more sensors than fit vertically
- **THEN** the panel grows and page scrolling reaches every row without nested scrolling

#### Scenario: Leaderboard has no entries yet
- **WHEN** the dashboard opens without leaderboard entries or recorded sensor observations
- **THEN** the replacement panel shows UNKNOWN for elapsed time per configured seat and an empty message if no seats exist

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

## ADDED Requirements

### Requirement: Daily availability panel
The dashboard SHALL replace the leaderboard with a shared local time axis and one labeled horizontal timeline per seat. It SHALL offer seven selectable dates, show online percentage, offline and unknown duration, and distinguish ONLINE, STALE, OFFLINE and UNKNOWN with a legend and accessible text.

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
- **THEN** the panel shows a retry option without presenting another day's data or implying a sensor outage

### Requirement: Protected availability history
The server SHALL require an authenticated administrator session for every daily history read.

#### Scenario: Direct request
- **WHEN** a caller supplies only a client-side login flag or an expired session
- **THEN** the server denies the request without disclosing history
