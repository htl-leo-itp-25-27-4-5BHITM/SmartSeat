# Proposal

## Why

The Pico currently publishes inverted on/off status messages, does not refresh continuous motion, and cannot reliably recover from network failures. A motion-only contract, automatic reconnection, and clearer console diagnostics will make device behavior easier to understand and operate.

## What Changes

- **BREAKING**: Replace the sensor payload's inverted `status` boolean with `motion: true`; update firmware and backend together. No no-motion messages are sent or accepted as occupancy observations.
- Send immediately when motion starts and periodically while motion remains active; preserve backend inactivity-based seat release.
- Recover from startup and runtime Wi-Fi/MQTT outages with bounded attempts and capped backoff, without routine rebooting.
- Publish only while connected. Do not record, queue, or replay offline sensor observations; inspect the current input after reconnection.
- Use non-retained observations and clear any legacy retained message during rollout.
- Add console logs with uptime, severity, component, connection/retry events, sensor transitions, and publication outcomes; keep routine refresh details at debug level and secrets out of logs.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `device-operation`: Motion-only publication, connected-only observation handling, reconnection behavior, periodic refresh, and structured diagnostics.
- `sensor-ingestion`: Readable motion-only payload validation and non-retained delivery safety.

## Impact

Affected areas are `project/C_Pi_Movement/C_PI/main.cpp`, firmware configuration/build integration, `SensorMessage`, `SensorService`, their repository callers/tests, and operating documentation. The MQTT topic remains `pico-data`; seat lifecycle timing and public APIs remain unchanged. Firmware and backend require a coordinated contract rollout. No offline storage, history reconstruction, remote configuration, new sensor types, or UI changes are included.
