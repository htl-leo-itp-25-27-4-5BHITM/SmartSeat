# Tasks

## 1. Public Map and navigation

- [x] 1.1 Remove the List navigation button, panel, render logic, and styles. Verify that the public entry opens Map by default, both remaining views work with the keyboard, and floor counts and QR floor focus still work.
- [x] 1.2 Validate map coordinates before placing markers and render an activation button for each unplaced seat in its floor panel. Test null, blank, out-of-range, and valid zero coordinates in the floor grouping. Verify that an unplaced free seat contributes to its floor count and that click, tap, Enter, and Space select one marker or text entry visibly and programmatically. Verify that hovering or tabbing to a different seat leaves the selection in place.
- [x] 1.3 Reapply the selection and preserve relevant keyboard focus during live map updates. Verify that an occupied seat's duration advances from its recorded start, that free and unknown seats and occupied seats without a valid start show no active duration, and that removing the selected seat clears the selection and restores the details prompt.

## 2. Chart layout and values

- [x] 2.1 Update chart sizing and filter wrapping. In a browser, check canvas bounds, labels, and controls on a short laptop screen and a phone, including after resizing with custom hours, all-day data, and long seat names. Verify there is no horizontal or nested chart scrolling.
- [x] 2.2 Replace the `Stundenwerte anzeigen` disclosure with the `Stunde prüfen` picker and readout. Verify the percentage and minutes against the plot with keyboard and touch. Use a fixture response with a positive value, zero, and a missing sample in the same filtered plot to check all three displays. Inspect 09:00, switch from 14 to 30 days, and switch from All day to School hours. Verify that 09:00 survives both async reloads while it remains available. Check fallback to the first plotted hour when the filter excludes 09:00. Filter the fixture to only zero and missing samples and verify the dated no-data message and cleared controls. Verify restoration of the saved period and hour filters after a page reload.

## 3. Dashboard cleanup and layout

- [x] 3.1 Remove the `Daten Generator` card, form-specific styling, and its JavaScript handlers and DOM lookups. Verify a fresh login, session restore, seat rename, and live snapshot render without accessing removed controls.
- [x] 3.2 Arrange seat tiles above inactivity duration and put sensor status above the leaderboard in the wider right column. Match the heights of inactivity duration and the leaderboard and keep the lists in the normal page flow. Distribute the available panel height across seat tiles and sensor rows. Verify that the last seat in an odd two-across grid leaves the right cell empty, that the name editor fills its existing tile, and that the leaderboard reserves space for five rows from the initial render.
- [x] 3.3 Verify aligned top and bottom edges for the two columns on desktop and laptop, including a short window. Check a typical small catalog and a large fixture. Verify that the lists show every row without nested scrolling or horizontal overflow. Check the tile positions with a seat editor open and the leaderboard height before and after five results arrive. Start a rename with the keyboard and type an unsaved name. Deliver a health-only snapshot and a snapshot with an occupancy change while the edited seat remains in the catalog. Verify that the draft and focus survive both updates and that keyboard save and cancel work. At phone width, verify all four cards stack, the page reaches every control, and seat rename, inactivity duration, leaderboard, and live sensor status remain usable.

## 4. Integration verification

- [x] 4.1 Run `node --test project/quarkus-java/src/test/js/frontend-logic.test.js`. Check the public and dashboard pages through their normal entry points at 1440 × 900, 1024 × 768, and 390 × 844. Verify that changing views, resizing, and receiving live snapshots cause no frontend errors.
