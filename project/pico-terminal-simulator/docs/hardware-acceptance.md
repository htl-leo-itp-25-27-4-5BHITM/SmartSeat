# Simulator acceptance and optional physical-hardware checklist

## Simulator acceptance

The simulator procedure is fully executable with Java 21, a real MQTT broker, the existing backend/dashboard, and no Pico SDK or physical Pico. It may establish evidence for exact MQTT payloads and metadata, broker-acknowledged scheduling, reconnect/no-replay behavior, backend ingestion, sensor-health transitions, occupancy/history independence, `/ws/seats`, and dashboard recovery.

Passing simulator, host-controller, backend, frontend, and broker tests does **not** complete `harden-admin-sensor-lifecycle` task 4.3. That upstream task remains an independent physical acceptance item.

## Optional physical Pico 2 W checklist

Run and record these only when the actual device/tooling is available:

- [ ] Pico radio associates with the intended access point under representative signal conditions.
- [ ] GPIO input and pull-down observe the real motion sensor's electrical transitions.
- [ ] USB serial initialization, bounded attach wait, and diagnostics work on the target host.
- [ ] Power removal/restoration and supply behavior match deployment expectations.
- [ ] Real Pico SDK and lwIP callbacks queue QoS 1 messages and report PUBACK/failure as expected.
- [ ] Wi-Fi loss, broker restart, active/inactive reconnect, and repeated sessions behave correctly on-device.
- [ ] Captured traffic remains solely `pico-data`, QoS 1, `retain=false`, with strict envelopes and suppressed redundant heartbeats.

Until each applicable item has device-derived evidence, report Pico radio, GPIO, USB serial, electrical power, and real SDK/lwIP behavior as **unverified by simulator results**.
