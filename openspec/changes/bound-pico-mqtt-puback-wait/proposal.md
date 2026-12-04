# Proposal

## Why

One unacknowledged QoS 1 publication occupies the Pico's only in-flight slot and blocks both motion and heartbeat until lwIP reports a timeout. A stall can push the sensor past the backend's default 35-second offline threshold, and a short movement detected while the slot is busy can disappear before the Pico can send it.

## What Changes

- Give every queued motion or heartbeat publication a five-second broker acknowledgment deadline. Advance capped MQTT backoff across consecutive acknowledgment failures until a publication receives a timely `PUBACK`.
- Define the default ten-second liveness interval as the target cadence for publication attempts. Measure broker acknowledgment separately against the five-second deadline.
- Preserve a detected motion start while the current session's publication slot is busy. After session recovery, sample the sensor again and publish current motion or an idle heartbeat.
- Verify deadline expiry with the host fake clock and with a physical Pico connected to a broker through a test proxy that withholds a selected `PUBACK` on an open connection.

## Capabilities

### New Capabilities

### Modified Capabilities

- `device-operation` defines the acknowledgment deadline, retry backoff, liveness attempt timing, and deferred motion publication within a live session.

## Impact

The change affects the Pico firmware, its host tests and its operating documentation. The existing MQTT contract and backend health timing apply throughout the firmware rollout.
