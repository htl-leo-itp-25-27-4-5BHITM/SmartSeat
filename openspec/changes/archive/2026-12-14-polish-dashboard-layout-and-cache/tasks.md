# Tasks

## 1. Direct interval inspection

- [x] 1.1 Replace interval selects and duplicate descriptions in availability.js and dashboard.css with interactive timelines. Update frontend-logic.test.js to assert no dropdowns and verify that live state, last-seen age, seven dates and daily totals remain visible.
- [x] 1.2 Implement pointer, touch and keyboard inspection. Add tests for short segments, accessible detail text, Escape, empty future time, same-day focus retention and clearing details on date changes.

## 2. Dashboard spacing

- [x] 2.1 Share the bottom and side padding in dashboard.css and transfer height from seat rows to duration form spacing. Compare tile heights and form gaps with the previous layout and verify all editor actions remain usable.
- [x] 2.2 Add browser regression coverage using five seats with loaded fonts and history at 100% zoom. At 1366x768, 1280x720 and 1280x600 assert matching padding, aligned columns and no document overflow or clipped controls, including during renaming and interval inspection.
- [x] 2.3 Exercise the 30-seat fixture and phone widths of 320 and 390 CSS pixels. Verify the last row is reachable through page scrolling and interval details stay within the screen.

## 3. Fresh assets on normal reload

- [x] 3.1 Configure static resource revalidation and add HTTP tests for /, /index.html, /dashboard.html, local scripts and styles. Check that mutable responses lack immutable caching and protected history retains private no-store headers.
- [x] 3.2 Use a build-derived revision for local scripts and styles on both pages. Check two packaged builds for changed asset URLs, correct dependency order and successful page initialization.
- [x] 3.3 Test both builds on the same origin in one cache-enabled browser profile. Warm the first build, switch releases and use normal reloads to verify the second build's HTML, JavaScript and CSS without deleting site data. Record legacy immutable-cache behavior separately.
- [x] 3.4 Test ordinary reload with a valid session and with an invalid session. Verify uninterrupted access for the former and the normal login flow for the latter. Run the frontend and affected Quarkus tests.
