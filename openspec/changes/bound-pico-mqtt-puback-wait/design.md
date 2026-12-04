# Design

## Context

See [proposal.md](proposal.md) for the failure mode. The Pico tracks one publication at a time. The lwIP callback reports the result, and the controller handles session teardown under the existing lwIP lock. The current callback-error test delivers `ERR_TIMEOUT` directly, so it only exercises recovery after lwIP responds.

## Goals / Non-Goals

The firmware controller owns publication timing and recovery. The existing MQTT envelopes and backend sensor-health settings apply throughout rollout. An independent subscriber can confirm broker delivery, and the backend last-seen timestamp can confirm ingestion.

## Decisions

1. **Track the deadline with the outstanding publication.** Use monotonic uptime and a named five-second firmware constant. Arm the deadline on successful local queueing. Measure acknowledgment at callback entry. Handle expiry at the first controller check at or after the deadline, before scheduling another publication, with the existing precedence for explicit Wi-Fi and MQTT loss. A callback arriving at or after expiry leaves timeout handling to the controller. Keep callbacks and teardown serialized by the lwIP lock. `mqtt_disconnect` clears the old library request and cancels its callbacks before the controller reuses the callback context.
2. **Schedule liveness from queue acceptance.** Set the next liveness attempt for one configured interval after the most recent accepted motion or heartbeat. For example, an idle heartbeat queued at second zero and acknowledged at second four is followed by the next attempt at second ten, subject to controller scheduling and slot availability. An accepted motion publication schedules the same timer as a heartbeat. The callback records acknowledgment separately and leaves the next attempt time in place. If a configured interval elapses while the slot is busy, service the due attempt on the first eligible check. Use current input to select the fallback message unless a deferred motion start has priority. Keep the short retry path for local queue rejection and use a fresh input reading on retry. The backend still derives health from accepted messages and its configured age thresholds.
3. **Carry MQTT backoff through failed publications.** Log the expired message type and timeout once and enter the existing capped, jittered MQTT retry path. After a deadline expiry or a request failure callback that requires reconnect, preserve the MQTT backoff across connection acceptance and any attempts to restore Wi-Fi. Each MQTT retry advances it within the existing cap. The first timely `PUBACK` clears the publication-failure state and resets the MQTT backoff. For recovery that only involves connection failures, retain the reset on connection acceptance. On every successful connection, read GPIO again and immediately attempt motion or an idle heartbeat.
4. **Preserve a detected motion start in the current session.** Use a single flag to coalesce sampled rising edges that occur while a publication is outstanding. After a timely acknowledgment frees the slot, the next controller check gives the flag priority over periodic refresh and fallback heartbeat, even if GPIO is already idle. Consume it on the deferred enqueue attempt, including queue rejection, so subsequent retries use a fresh reading. Clear the flag on session teardown along with the outstanding publication. A periodic refresh still represents current active input.

## Risks / Trade-offs

- **An expired publication can already have reached the broker.** A withheld `PUBACK` may leave backend health `ONLINE`. Record timeout evidence at the Pico and verify backend health recovery after a separate interruption long enough for `lastSeenAt` to age past the online threshold. Backend ingestion already tolerates duplicate valid motion delivery.
- **Several detected motion starts can share one observation.** A one-slot flag is sufficient to signal occupancy during a brief burst on a live session. It preserves the first opportunity to send motion and retains the current no-replay behavior during recovery.
- **Host tests use a fake clock and SDK.** On a physical Pico, use an MQTT test proxy that forwards the selected QoS 1 publication, records and withholds its matching `PUBACK`, and leaves the connection open until the Pico initiates teardown. Forward ACKs on the replacement connection and capture the broker traffic and Pico serial timing. The simulator broker test provides a starting point for the proxy.

## Migration Plan

Build and flash the firmware on one Pico and observe its serial logs, broker traffic, and dashboard state before updating other units. The installed backend already accepts the same topic and payloads, so devices can be upgraded independently. If rollback is needed, reflash the previous compatible firmware.
