# Proposal

## Why

Deployed Picos stop reporting and, so far, only unplugging them has brought them back. The firmware never rebuilds the Wi-Fi association while the radio driver still reports a link, leaves radio power saving enabled, and has no watchdog, so several faults can only end with a manual power cycle. A live rollout needs units that recover unattended.

The root cause of the observed outages is not proven: no serial capture of a failure exists. This change therefore closes the known gaps, adds a restart of last resort that covers unknown faults, and records why a unit restarted.

## What Changes

- Rebuild the Wi-Fi association after two consecutive MQTT failures without a broker response, even if the driver still reports the link as up.
- Turn off radio power saving on these mains-powered units.
- Restart the Pico through the hardware watchdog when the controller stops running, and retry failed radio or MQTT initialization by restarting instead of halting.
- Restart the Pico in a controlled way after five minutes without a broker response. Double that wait after each unsuccessful restart, up to 60 minutes.
- Shorten attempt deadlines and the retry cap so that a single disturbance can end before the backend's 35-second offline threshold.
- Log the restart cause and recovery counters at startup. Optionally publish them with the signal strength on a separate `pico-diagnostics` topic, off by default.
- Use a release build for deployed units.

## Capabilities

### New Capabilities

### Modified Capabilities

- `device-operation`: adds Wi-Fi rejoin, watchdog, last-resort restart, recovery timing and restart diagnostics, and changes connection recovery to escalate beyond MQTT retries.

## Impact

- Pico firmware, its host tests, build configuration and README in `project/C_Pi_Movement/C_PI`.
- The retry cap and parity table of the terminal simulator, which mirror the firmware.
- `pico-data`, its payloads and the backend stay unchanged. `pico-diagnostics` has no backend consumer and needs publish permission from the external broker operator before anyone enables it.
- Builds on the firmware from `bound-pico-mqtt-puback-wait`. The two changes modify different requirements.
