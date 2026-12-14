# Design

## Context

The desktop grid gives spare height to the seat list. The duration card takes its minimum content height and the compact layout reduces bottom padding to 0.5rem. Each timeline currently uses a select for interval details and focus restoration. The deployed HTML, scripts and CSS return `public, max-age=86400, immutable`. Only the dashboard adds timestamps to local asset URLs.

## Goals / Non-Goals

Fit the standard five-seat workspace at default zoom, keep every interval accessible and let users pick up releases through ordinary reloads. Preserve phone scrolling, valid sessions and API privacy. Session persistence across server restarts, third-party CDN policy and history calculations are outside this change.

## Decisions

1. Use one responsive spacing value for the dashboard's side and bottom padding. Reserve more left-column height for the duration form through responsive padding and gaps. Reduce tile height evenly across the three rows while preserving editor space. Let content determine the minimum height so long lists remain reachable. Fixed panel heights or hidden overflow would clip editors and larger catalogs.
2. Replace the select and duplicate mobile description with one focusable timeline per seat and an on-demand detail bubble anchored to the selected interval. Pointer hover, click and tap identify the interval. Arrow keys move between adjacent intervals, including very short ones. Expose the selected details to assistive technology and support Escape to dismiss. Keep selection by seat ID and interval start on same-day refresh, clear it on date change and ignore future time. A hover-only title would exclude touch and keyboard use.
3. Serve both HTML entry points and local JavaScript and CSS with a policy requiring revalidation before reuse, such as Cache-Control no-cache. Use release-specific asset URLs shared by both pages to avoid reusing older immutable assets. Preserve dependency order, including frontend-logic before its consumers. Use one build-derived revision per release instead of a fresh timestamp per request. Leave the pinned Chart.js CDN URL and protected API headers intact.
4. Keep cache handling independent of authentication. Never clear cookies or browser storage to refresh assets. AdminSessions stores valid tokens in memory, so a server restart can still require a new login.

## Risks / Trade-offs

- Existing immutable HTML can prevent a browser contacting the server during the initial transition. Check the first upgrade separately and document any remaining lifetime of the old one-day policy. New headers can only affect responses the browser receives.
- Compact screens may have little space for details. Keep the bubble inside the viewport without resizing the page, and test the first and last interval near each edge.
- Conditional requests add network traffic. Verify that unchanged assets can be reused after validation and that changed content never gets a stale validation result.

## Migration Plan

Ship the pages, asset revisions and response policy together. Compare a warm-cache reload against the new package on the same origin. Roll back the complete package together if asset loading fails.
