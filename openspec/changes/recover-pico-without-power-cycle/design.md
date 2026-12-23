# Design

## Context

See [proposal.md](proposal.md) for motivation. The controller in `main.cpp` is one state machine, called every 50 ms under the lwIP lock. Three details shape the approach:

- In `RETRY_WAIT` with the MQTT layer selected, `tick()` starts MQTT again whenever the link status is `CYW43_LINK_UP`. Nothing moves from repeated MQTT failure to a Wi-Fi rejoin.
- `cyw43_tcpip_link_status` reports `CYW43_LINK_UP` from the lwIP interface flags and address. In SDK 2.2.0 the driver clears the link only on `DISASSOC` or link-down events, and handles `DEAUTH_IND` only for reason 2. The status can therefore outlive a usable connection.
- The SDK enables power saving mode PM2 by default (`CYW43_DEFAULT_PM`). The firmware does not override it.

An earlier firmware rebooted on every failed acknowledgment. `overhaul-pico-motion-reporting` removed that because it lost diagnostic context and did not provide controlled recovery. The restart in this change is the last step of a ladder and records its cause.

## Goals / Non-Goals

**Goals:**

- Every fault that unplugging the Pico fixes by restarting the firmware or the radio ends without a person.
- A restart leaves evidence of its cause.

**Non-Goals:**

- Faults of the power supply, cable or motion sensor. A Pico restart does not remove power from the sensor.
- Offline buffering, remote firmware updates, a backend consumer for diagnostics, and changes to backend health thresholds.
- Merging or changing the open `bound-pico-mqtt-puback-wait` tasks.

## Decisions

1. **Escalate in three steps.** MQTT retry, then Wi-Fi rejoin, then restart. A counter of consecutive MQTT failures lives in `app` and is cleared only by a timely `PUBACK`, matching the backoff rule of the PUBACK change. CONNACK rejections prove that the network path works, so they do not count. The threshold is two because an acknowledgment timeout followed by a failed connection already spans about 24 seconds. *Alternative:* re-initialize the radio with `cyw43_arch_deinit`. Rejected because it tears down lwIP and the async context under a live MQTT client, and a restart resets the radio more reliably: the driver toggles the radio's power pin during startup.

2. **Make the old link visibly end before rejoining.** Add a `WIFI_LEAVING` state. It closes the MQTT session, calls `cyw43_wifi_leave`, and waits until the status is no longer up. After two seconds it calls `cyw43_cb_tcpip_set_link_down` itself, since a radio that already lost its association may send no event. Only then does it start the join. Waiting first also prevents a late `DISASSOC` event from cancelling the new join. The rejoin starts without an additional retry delay. *Alternative:* call the join directly. Rejected because the next tick would see the stale status and report success.

3. **Disable power saving once** with `cyw43_wifi_pm(&cyw43_state, CYW43_NONE_PM)` after enabling station mode. The driver sets PM2 only when the interface comes up, so the setting survives rejoins.

4. **Feed the watchdog only from the main loop.** Use a 15-second timeout, below the RP2350 limit of about 16.7 seconds. Enable it after the configuration checks and before radio initialization, and feed it between initialization steps and after every `tick()`. A radio whose commands each time out after one second can also exceed the limit, which is a wanted restart. Move broker address parsing before radio initialization so that every configuration error ends in the existing idle loop with the watchdog off. The bounded wait after a failed initialization feeds it as well, since that wait can be longer than the timeout. Allow the watchdog to pause under a debugger. *Alternative:* feed it from a timer. Rejected because the timer could keep running while the controller is stuck.

5. **Restart after missing broker responses, regardless of the suspected layer.** The root cause is unproven, so the last step must not depend on a correct diagnosis. The cost is a restart during broker outages longer than five minutes. That loses nothing, because the device buffers nothing, and the doubling wait limits it to one restart per hour. *Alternative:* restart only if DHCP also fails. Rejected because a fault in the TCP or MQTT state would still need someone to unplug the unit.

6. **Keep restart state in watchdog scratch registers 0 to 3**: a magic value, the cause, the count of all consecutive automatic restarts and the count of last-resort restarts. The last-resort wait depends only on its own count, so failed initializations or hangs cannot push it to 60 minutes. The SDK uses registers 4 to 7. Write the cause before a controlled restart and `running` otherwise, so an expired watchdog with `running` means a hang. A requested reset, for example over USB, is not an expiry and counts as power-on. Treat missing magic or a non-watchdog boot as power-on. Clear both counts on the first timely `PUBACK`. `cyw43_arch_init()` does not start the radio chip, and `cyw43_arch_enable_sta_mode()` returns nothing, so check the station flag in `cyw43_state.itf_state` afterwards. After a failed initialization, store the cause first, then wait one second before the first restart, doubling with the total count up to 60 seconds. Skip the 10-second USB console wait after automatic restarts. USB has not reconnected at that point, so the main loop repeats the cause once when `stdio_usb_connected()` first becomes true.

7. **Shorten the timing defaults.** `WIFI_ATTEMPT_MS` 15000, `MQTT_ATTEMPT_MS` 8000, `RETRY_CAP_MS` 8000. For an unusable link directly after a heartbeat at second 0, the expected sequence is: next heartbeat at 10, timeout at 15, reconnect at about 16, failure at about 24, leave until at most 26, rejoin and MQTT until about 31. The recorded hardware start joined Wi-Fi within about eight seconds of boot, including the console wait. The simulator uses the same cap so that its parity table stays true.

8. **Write the LED only when it changes.** The LED sits behind the radio, so each write is a radio command under the lwIP lock. Today that happens twice per second even without a change.

9. **Send diagnostics separately at QoS 0.** The backend rejects envelopes with extra fields, so adding values to the heartbeat would turn sensors offline. A separate topic leaves the `pico-data` contract alone. Firmware and backend can be updated in any order, and older backends never see the topic. QoS 0 leaves the single QoS 1 slot free. `DIAGNOSTICS_INTERVAL_MS` defaults to 0 because some brokers close the connection on an unauthorized publish, which would itself cause outages. Enable it only after the broker operator confirms the permission.

10. **Deploy release builds.** The local build directory is currently configured as `Debug`. Log the build type at startup and document `-DCMAKE_BUILD_TYPE=Release` with a fresh build directory. The watchdog covers assertions that remain.

11. **Abort dead connections.** `mqtt_disconnect` closes gracefully, so lwIP keeps unacknowledged data for retransmission. Each segment takes about 1500 bytes of the heap, and a few of them prevent the next `CONNECT` from being queued. Abort the connection before `mqtt_disconnect`, which needs the private lwIP header `mqtt_priv.h`, and raise `MEM_SIZE` from 4000 to 16000 bytes. *Alternative:* only a larger heap. Rejected because dead connections would still pile up during long outages.

## Risks / Trade-offs

- [The actual cause may be power, the cable or the sensor] → Task 5.1 collects evidence while the failed unit keeps its power. A unit that stays dead despite the watchdog points to hardware.
- [A broker outage causes unnecessary Wi-Fi rejoins] → At most one per 60 seconds, and there is nothing to publish during that time.
- [Existing host tests and the README assume that MQTT failures never touch Wi-Fi] → The tasks name the affected tests. Their changed expectations follow from this change and are not regressions.
- [Shorter deadlines could abort slow joins on a weak access point] → The values stay compile-time settings. Measure join times at the real location before the rollout.
- [An earlier diagnosis suspected an unconditional `cyw43_wifi_leave` before connecting] → That stall was later traced to missing configuration. Leave is now called only on an established link, and the hardware tests cover it.
- [Closed but unacknowledged TCP connections hold memory from lwIP's 4000-byte heap for a while] → Repeat the unusable-link test on hardware. If memory runs out, MQTT start fails and the ladder continues to the restart.
- [Host fakes cannot prove radio or watchdog behavior] → Physical tests are separate, required tasks.

## Migration Plan

1. Finish the hardware checks of `bound-pico-mqtt-puback-wait` on the same test unit.
2. Flash one Pico with a release build, run the fault tests, then the seven-day soak test at the real location.
3. Flash the remaining units one at a time. No backend deployment is needed.
4. To roll back, flash the previous firmware image. Topic and payloads are compatible in both directions.
