# Tasks

## 1. Radio setup and timing

- [x] 1.1 Disable radio power saving after station mode is enabled and log a warning if that fails. Extend the SDK fakes and verify in a host test that the call precedes the first Wi-Fi attempt and that a failure does not stop startup.
- [x] 1.2 Set the defaults for `WIFI_ATTEMPT_MS`, `MQTT_ATTEMPT_MS` and `RETRY_CAP_MS` to 15000, 8000 and 8000, and update the README settings table and checklist. Verify that the existing deadline and backoff host tests pass at both log levels.
- [x] 1.3 Set the simulator's retry cap to 8 seconds and update its parity table. Verify with the simulator unit tests.
- [x] 1.4 Write the LED only when its value changes. Verify with a host test that counts LED writes during unchanged input.

## 2. Wi-Fi rejoin

- [x] 2.1 Count consecutive MQTT failures and reset the count on a timely `PUBACK`. In host tests, cover acknowledgment timeout, connection deadline, lost session, failed connection start, and CONNACK rejections that do not count. Check that `wifi_rejection_and_mqtt_backoff_cap` still causes no rejoin.
- [x] 2.2 Add the leaving state and the forced rejoin. In host tests, keep the link reported as up and verify that MQTT starts only after a new association, that a missing link-down event is handled after two seconds, that rejoins start at least 60 seconds apart, and that the MQTT backoff is preserved. Adapt `repeated_publication_failures_increase_backoff_until_ack` to the rejoin after the second failure. `mqtt_deadline_and_wifi_preserved` and `repeated_mqtt_recovery_reuses_client` must still pass, because they contain a single failure or acknowledged publications in between.
- [x] 2.3 Add a host test for the full sequence in the spec: unusable link after an acknowledged heartbeat, rejoin and MQTT connection within five seconds, next publication attempt before second 35. Document the escalation in the README and correct its checklist entries that expect Wi-Fi to stay connected while the broker is absent.
- [x] 2.4 Abort dead connections instead of closing them gracefully and enlarge the lwIP heap. Verify in host tests that a session is aborted before it is replaced, and on a physical Pico that repeated 40-second outages no longer delay the reconnect.

## 3. Watchdog and restart

- [x] 3.1 Move broker address validation before radio initialization and use the idle error loop for every configuration error. Verify in host tests that missing and invalid configuration neither start the radio nor enable the watchdog.
- [x] 3.2 Enable the 15-second watchdog before radio initialization and feed it only from the initialization steps, the wait after a failed initialization and the main loop. Verify in host tests that long outages keep feeding it and that nothing feeds it from a callback.
- [x] 3.3 Store the restart cause and count in the scratch registers, log them at startup, repeat the entry once when a serial monitor first connects, and skip the console wait after automatic restarts. In host tests, cover power-on, hang, failed initialization, last-resort restart, invalid register contents and a monitor that connects late.
- [x] 3.4 Restart after failed radio initialization or MQTT client allocation, with the wait from the design. Verify both paths, the growing wait, that the watchdog is fed during it, and that these restarts do not lengthen the last-resort wait in host tests.
- [x] 3.5 Add the last-resort restart. In host tests, verify the restart at five minutes, the waits of 10, 20, 40 and 60 minutes, the reset by a timely `PUBACK`, no restart while the broker rejects connections, and a restart when connections are accepted but never acknowledged.
- [x] 3.6 Log the build type at startup and document the release build, restart causes and restart timing in the README. Verify that a fresh release build for `pico2_w` with SDK 2.2.0 produces `C_PI.uf2`.

## 4. Optional remote diagnostics

- [x] 4.1 Add the `pico-diagnostics` message behind `DIAGNOSTICS_INTERVAL_MS`, default 0. In host tests, verify that the default build sends nothing, and that an enabled build sends the documented fields non-retained at QoS 0, contains no credentials or network name, and leaves the heartbeat schedule unchanged when queueing fails.
- [x] 4.2 Document topic, fields, the default and the required broker permission in the README. With a local broker and the existing backend, verify that diagnostics messages change neither sensor health nor occupancy and that heartbeats are still processed.

## 5. Hardware acceptance

- [ ] 5.1 Record which firmware build the failing unit runs, its power supply and its cable. At the next outage, collect evidence before unplugging anything: does the LED still follow motion (the current firmware updates it only while connected), does the Pico answer a ping (the network may block this), and does an independent subscriber still receive its messages? Do not move its USB cable, since that removes the power. For serial evidence, run the unit on a logging computer from the start. Store the result in `verification.md` of this change.
- [x] 5.2 On a physical Pico, block all traffic while the Wi-Fi link stays up. Verify in the serial log the forced rejoin and a fresh acknowledged publication without a restart. Repeat it 20 times and check that connection starts do not begin to fail.
- [ ] 5.3 On a physical Pico, verify recovery after an access point restart, a broker restart and a broker outage of more than five minutes. The last case must show a controlled restart with the correct cause in the next startup log.
- [x] 5.4 On a physical Pico, block the controller loop with a test-only build. Verify the restart within 20 seconds and the logged hang. Confirm that the test code is absent from the release build.
- [ ] 5.5 Run one unit with the release build at the real location for seven days. Capture restart causes with a permanently attached serial logger, or with `pico-diagnostics` once the broker operator has confirmed the permission. Pass criteria: nobody touches the unit, and every `OFFLINE` interval in the sensor availability history ends on its own. Record intervals and restart causes in `verification.md`.
