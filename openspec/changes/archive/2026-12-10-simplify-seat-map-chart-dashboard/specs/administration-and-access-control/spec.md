# Administration and Access Control Delta

## MODIFIED Requirements

### Requirement: Responsive administrative workspace
The administrative workspace SHALL keep all authorized controls and results readable, reachable, and operable at supported desktop, laptop, and phone viewport sizes. It SHALL present seat management, inactivity duration, leaderboard, and sensor status with consistent card headings, padding, and spacing. The dashboard SHALL omit synthetic history generation controls.
Seat renaming SHALL be operable with a keyboard and SHALL preserve the open editor, draft, and focus across live updates while the seat remains in the catalog.

#### Scenario: Wide viewport
- **WHEN** the dashboard is open on a wide viewport
- **THEN** seat management sits above inactivity duration in the left column, and sensor status sits above the leaderboard in the wider right column
- **AND** the two columns share top and bottom edges, and each card has space for its controls or list
- **AND** inactivity duration and the leaderboard have the same height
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
- **WHEN** the leaderboard requires more space than fits on screen
- **THEN** its panel grows to include every entry, and the page can scroll to the final entry
- **AND** the panel and list have no scrollbar of their own

#### Scenario: Leaderboard has no entries yet
- **WHEN** the leaderboard is empty or waiting for its first results
- **THEN** the panel reserves the height of five standard result rows and displays an empty message
- **AND** the panel can grow when results require more space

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
