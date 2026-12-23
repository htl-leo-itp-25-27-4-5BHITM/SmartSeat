# Proposal

## Why

An exception while the backend processes one sensor message, for example during a short database outage, ends the MQTT consumer until the application restarts. Every sensor then turns `OFFLINE` although the Picos keep publishing and the broker keeps acknowledging. The current health checks do not report this state.

This is a gap found by reading the code and the messaging library. It is not the likely cause of the outages observed so far, because those ended after unplugging the Pico. It should still be closed before a live rollout, since it affects all seats at once.

## What Changes

- Contain failures to the message that caused them: log the failure, consume the message and continue with the next one.
- Limit how long a hung database connection can block message processing.
- Report a permanently stopped consumer in the MQTT health group and as failed application liveness, so that Kubernetes restarts the application. Broker and database outages keep liveness healthy.
- Verify recovery from a database outage in the release check without restarting the application.

## Capabilities

### New Capabilities

### Modified Capabilities

- `sensor-ingestion`: adds isolation of processing failures.
- `runtime-and-deployment`: adds detection of a permanently stopped sensor consumer.

## Impact

- `SensorService`, `MqttHealth`, a new liveness check, `application.properties` and their tests in `project/quarkus-java`.
- The release check in `project/quarkus-java/scripts/verify-release.mjs`.
- No change to the MQTT contract, database schema, REST or WebSocket interfaces, or Pico firmware. It can be deployed independently of `recover-pico-without-power-cycle`.
