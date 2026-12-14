# Design

## Context

SensorHealthService derives live status from accepted messages and a one-second age check. Its published-state cache can be overwritten by a broadcast. UserResource currently returns HTTP 200 on successful login and dashboard.js stores a browser flag. Production validates an externally migrated PostgreSQL schema. Development uses H2.

## Goals / Non-Goals

**Goals** — Preserve observed availability across restarts, bound storage by calendar date, and let administrators compare outages across seats.

**Non-Goals** — Diagnose physical failure causes, reconstruct pre-deployment history, change live health semantics, redesign unrelated authorization or remove existing analytics APIs.

## Decisions

1. **One interval per transition.** Use sensor_health_history with a stable seat ID, state, UTC started_at and nullable ended_at. Index seat and start, index end for cleanup and enforce one open interval per seat. Serialize receipt and timer transitions per seat independently of the broadcast cache. Before replacing lastSeenAt, account for crossed thresholds using the previous evidence and configured limits. Close and open in one transaction. Repeated heartbeats need no history insert. Periodic samples would miss short interruptions.
2. **Monitor the observer.** For the current single backend, checkpoint the last completed health evaluation in one shared row every ten seconds. Advance only after successful history writes. On restart close old open ranges at the last confirmed point (at least each range's start), reset runtime health normally and leave gaps unknown. Treat failed recording as a gap until recovery, log failures and keep live occupancy processing independent. Do not persist assumed compatibility ONLINE as observed uptime.
3. **Local days, UTC storage.** Calculate both boundaries independently with smartseat.time-zone (Europe/Vienna by default). Intersect half-open ranges with the requested day and server time. Fill gaps, then aggregate actual durations before rounding. Shortly after local midnight and at startup, serialize cleanup with writes, delete rows ending by the cutoff and truncate surviving starts in one transaction. Validate the date window on every read even if cleanup failed.
4. **Authenticated daily snapshot.** Extend successful administrator login with an opaque expiring server session and HttpOnly SameSite cookie, Secure in HTTPS deployments. Reject missing or expired sessions with 401 and non-admin access with 403. Prompt for login on expiry. GET /api/dashboard/sensor-history?date=YYYY-MM-DD returns zone, local date, start, next midnight, as-of instant and seats with IDs, current names, UTC intervals and summaries. Disable shared caching.
5. **Dashboard rendering.** Use proportional HTML segments and a keyboard-accessible interval list for short events. Show offsets for repeated local hours. Fetch on selection, reconnect, midnight and coalesced health changes after persistence. Ignore stale responses. Extend today's last known segment while connected and refresh totals, freezing on disconnect. Keep the existing live card and WebSocket payload.

## Risks / Trade-offs

- Abrupt shutdown → up to one checkpoint period of uncertain time may appear unknown. Never infer continued uptime across restart.
- Rapid state changes → retention bounds age but row count varies. Check query plans and cleanup under repeated transitions.
- Process-local sessions → restart requires a fresh login. Multiple writers would require shared sessions and coordinated history ownership.

## Migration Plan

Deploy the next additive database migration before the validating backend. Mirror mappings in H2 and check runtime grants. Start with empty history and no synthetic backfill. Deploy dashboard assets with the API. For rollback restore previous assets and backend together, retain additive tables and schedule equivalent expiry cleanup while the new scheduler is absent.
