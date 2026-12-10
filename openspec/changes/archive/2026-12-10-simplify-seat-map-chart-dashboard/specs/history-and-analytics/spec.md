# History and Analytics Delta

## MODIFIED Requirements

### Requirement: Accessible analytics values
Every value represented graphically SHALL also be obtainable without precise pointer hovering. The Chart SHALL provide a labeled hour picker that works with touch and keyboard and shows the selected hour's values in readable text. The Chart SHALL omit the `Stundenwerte anzeigen` disclosure. The presentation SHALL remain usable when series values differ substantially.

#### Scenario: Inspect an hour with pointer or keyboard
- **WHEN** a user points near an hourly position on the plot or chooses that hour with the keyboard
- **THEN** the system exposes the hour and values for all applicable seat series at that position

#### Scenario: Request textual values
- **WHEN** a user chooses an hour in a populated chart without using the graphical canvas
- **THEN** the system shows the hour interval and each catalog seat's percentage and average occupied minutes using the same filtered data as the plot
- **AND** it distinguishes a missing sample from a recorded zero

#### Scenario: Change the chart filters
- **WHEN** a new period or hour filter takes effect and the selected range contains recorded occupancy
- **THEN** the picker offers only the hours in the updated plot
- **AND** after any required fetch, the readout uses the updated values for the previously inspected hour if it is still in the plot or the first plotted hour otherwise

#### Scenario: No recorded occupancy in the selected range
- **WHEN** the selected period and hour filter contain no recorded occupancy
- **THEN** the Chart shows the explicit no-data message with the selected dates
- **AND** the hour picker and readout are cleared and hidden

#### Scenario: Large differences between values
- **WHEN** one displayed value is substantially larger than another
- **THEN** both values remain discoverable and are not made unreachable by the larger visual mark

## ADDED Requirements

### Requirement: Responsive chart layout
The Chart plot, filters, and hourly readout SHALL fit the available content width at supported desktop, laptop, and phone viewport sizes. Axes, series names, and controls SHALL remain readable and reachable without horizontal scrolling or a nested chart scrollbar.

#### Scenario: Narrow viewport
- **WHEN** a visitor opens the Chart on a phone-sized viewport with custom hour filters or long seat names
- **THEN** the controls and textual results wrap as needed and the canvas stays within its chart card

#### Scenario: Short viewport and resize
- **WHEN** a visitor opens the Chart in a short desktop viewport or resizes an already visible Chart
- **THEN** the plot resizes with its card and keeps its labels and controls accessible
- **AND** the page can scroll vertically when the complete Chart needs more room
