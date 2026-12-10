# Tasks

## 1. Live seat duration in the List

- [x] 1.1 Add elapsed text to occupied List rows using the same absolute start and formatter as seat details. Verify with a browser that a focused row retains focus across ticks, repeated occupancy updates preserve the start, and free or unknown rows omit the duration.

## 2. Rolling history aggregation

- [x] 2.1 Calculate per-seat hourly averages for the last 14 or 30 complete local days, with an all-days or weekdays denominator. Add repository coverage for quiet days, weekend exclusion, 09:00 overlap, sessions crossing the range boundaries, the per-day cap, and skipped and repeated local hours.
- [x] 2.2 Expose the dedicated average endpoint with date range and catalog metadata. Verify supported input combinations, rejection of invalid parameters, a range with no history, and compatibility of the existing historical and live routes in Quarkus tests.

## 3. Chart controls and rendering

- [x] 3.1 Show two keyboard-accessible period choices and default to Last 14 days. Verify in browser that the hour filters still apply and that selecting Last 30 days updates the date range.
- [x] 3.2 Render the selected dates prominently above the plot, including for an empty selection. Verify consistent percentages and average minutes in chart inspection and accessible text, and run the frontend coverage for filtering and empty data.
- [x] 3.3 Guard period and day-set requests against stale results and refresh a visible rolling period at local midnight. Verify in browser that rapid switching keeps the latest selection.
- [x] 3.4 Persist the selected period, hour preset, and last valid custom bounds in browser-local storage. Verify reload, invalid custom edits, and unavailable or malformed storage in a browser.

## 4. Integration verification

- [x] 4.1 Run the Quarkus verification build and the frontend Node test suite. Check the List and Chart by keyboard on desktop and a narrow viewport, including the highlighted date range.
