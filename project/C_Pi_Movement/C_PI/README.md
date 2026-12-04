# Pico motion reporting

The firmware and backend use strict motion and heartbeat envelopes on `pico-data`:
`{"messageType":"motion","data":{"id":"2","motion":true}}` and
`{"messageType":"heartbeat","data":{"id":"2"}}`.
The backend also accepts positive integral numeric ids. It rejects legacy `status`,
mixed contracts, false/non-boolean motion, invalid ids, unknown seats, malformed
JSON and retained observations. It consumes rejected messages so ingestion continues.
Stored seat status remains false for occupied. Existing seat fields and the
array-shaped `/ws/seats` contract remain unchanged while health fields are additive.

## Configuration and build

Use Pico SDK 2.2.0, its ARM toolchain, CMake and Ninja. The target is `pico2_w`.
Put Wi-Fi and broker values in a local `.env` beside `CMakeLists.txt` using `KEY=value` lines. CMake embeds them in an ignored build header; optional surrounding quotes are supported. Rebuild and reflash after configuration changes. Runtime `std::getenv()` cannot access the PC environment from a Pico. The existing `WLANConf.h` remains a fallback for literal settings:
`WIFI_NAME`, `WIFI_PASSWORDV`, `MQTT_SERVERV` (an IP address), and optional
`MQTT_USERNAMEV` / `MQTT_PASSWORDV`. Keep credentials out of console captures,
commits and command history. MQTT uses port 1883 and a 60 second keepalive.

`MotionConfig.h` supplies overridable compile-time settings:

| Setting | Default | Meaning |
| --- | --- | --- |
| DEVICE_NAME | "2" | Positive integer seat id as a string; must exist in backend |
| MOTION_REFRESH_MS | 5000 | Current active motion refresh interval |
| LIVENESS_INTERVAL_MS | 10000 | Target time from queue acceptance to the next liveness attempt |
| WIFI_ATTEMPT_MS | 30000 | Wi-Fi attempt deadline |
| MQTT_ATTEMPT_MS | 15000 | MQTT acceptance deadline |
| RETRY_INITIAL_MS | 1000 | Initial retry delay per network layer |
| RETRY_CAP_MS | 30000 | Maximum delay, including up to 250 ms jitter |
| LOG_LEVEL | 2 | 0 ERROR, 1 WARN, 2 INFO, 3 DEBUG |

Change the header defaults or provide compiler definitions. GPIO 18 is sampled
online every 500 ms and when a current reading is needed for a due publication.
A reconnect samples immediately. Startup waits at most 10 seconds for a USB serial
monitor to capture initialization messages.

The Pico allows one QoS 1 publication in flight. Acceptance into the local send
queue schedules the next liveness attempt, whether the accepted publication is
motion or a heartbeat. Each publication then has five seconds
(`MQTT_PUBACK_TIMEOUT_MS`) for its broker acknowledgment. When the liveness attempt
is due, an eligible motion observation takes priority over an idle heartbeat.
If the slot is busy, the Pico services the attempt on the first check with a free
slot. Local queue rejection schedules a short retry using a current GPIO reading.

The Pico remembers one detected motion start while the slot is busy. After a
timely acknowledgment, it attempts to send that observation first, even if the
input is already idle. Teardown clears both the in-flight request and any deferred
motion. After reconnect, the current GPIO reading selects motion or a heartbeat.
The lwIP lock serializes callbacks and session cleanup before the controller
reuses the client and callback context.

When the ACK deadline expires on a connected session, the controller logs
`motion acknowledgment timeout` or `heartbeat acknowledgment timeout` with the
retry delay and closes the session. Wi-Fi and MQTT backoff are independent and
capped. MQTT normally resets backoff when a connection succeeds. After a
publication acknowledgment timeout or error, the Pico carries MQTT backoff
across successful connections until the first timely `PUBACK`.

Set `PICO_SDK_PATH` and `PICO_TOOLCHAIN_PATH` for the installed SDK/toolchain, then:

```text
cmake -S project/C_Pi_Movement/C_PI -B project/C_Pi_Movement/C_PI/build -G Ninja -DPICO_BOARD=pico2_w
cmake --build project/C_Pi_Movement/C_PI/build
```

The resulting `build/C_PI.uf2` can be flashed in BOOTSEL mode.
Run backend tests from `project/quarkus-java` with `mvnw.cmd clean test` on Windows
or `./mvnw clean test` elsewhere, using a supported JDK (project release: 21).

The refresh interval plus polling/network delay must stay comfortably below the
actual backend inactivity duration. Seed configuration is 35 seconds, for which
5 seconds provides margin. An administrator can change the duration: verify the
deployed value before rollout and adjust firmware if needed. Offline seats may
expire normally; motion occurring entirely offline is intentionally lost.

## Coordinated rollout and rollback

1. Save compatible previous firmware/backend builds for rollback and stop old devices.
2. Clear the broker's retained `pico-data` value before enabling the new contract.
   Using a broker client configured privately with the correct credentials, publish
   an empty retained payload on `pico-data` (for example, Mosquitto's `-t pico-data
   -r -n` options). Do not put credentials in shared commands or captures.
3. With devices still stopped, subscribe using a fresh broker client and confirm
   no retained observation arrives. Deploy the backend with
   `smartseat.sensor.accept-flat-motion=true`, then flash envelope firmware.
4. Confirm active motion starts occupancy, heartbeats never affect occupancy,
   queued motion suppresses redundant heartbeats, and dashboard health moves
   through the configured thresholds.
5. Observe the backend's seat-id-only legacy-use telemetry. After all devices use
   envelopes, optionally set `smartseat.sensor.accept-flat-motion=false` and restart.
6. For rollback, re-enable compatibility before restoring old firmware. Stop devices
   and clear the retained topic again before restarting. Do not replay the maintenance window.

QoS 1 uses non-retained publications and clean MQTT sessions. An in-flight message
can have an ambiguous outcome at disconnect; duplicate observations refresh the
same interval. A broker acknowledgment does not confirm backend processing.

## Physical acceptance checklist

Capture serial at INFO, then DEBUG for refresh detail, and a broker subscription
trace. Logs contain monotonic uptime, severity and component. INFO should show
startup, connection changes, active/inactive transitions and initial queue/ack;
DEBUG adds successful periodic queue/ack events. Errors remain visible at INFO.
Never include reusable secrets in the evidence.

- Boot with Wi-Fi absent: attempts expire within 30 s; retries cap at 30 s.
- Boot with broker absent: MQTT attempts expire within 15 s; Wi-Fi stays connected.
- Drop Wi-Fi during motion, restore it, and repeat; recovery needs no power cycle.
- Restart the broker while Wi-Fi stays up; MQTT recovers independently.
- Reconnect with active input: one immediate current observation, then refreshes.
- Reconnect with inactive input, including after a complete offline pulse: one current heartbeat, never a replayed motion observation.
- Force queue exhaustion/acknowledgment failure: visible warning, no reboot or backlog;
  later attempts sample current input. Repeat reconnects to check stable client use.
- Hold motion longer than backend timeout: one occupied interval with unchanged start.
- End motion: no false observation; release occurs after the last observation plus timeout.
- Resubscribe/restart backend without current motion: no retained occupancy reappears.
- Leave the connected sensor idle for several intervals: only strict heartbeat envelopes
  appear on `pico-data`, at non-retained QoS 1, and no occupancy/history changes occur.
- Hold motion through a heartbeat deadline: the motion envelope wins and
  no redundant heartbeat appears for that liveness interval.
- Unplug the Pico after an accepted envelope: the dashboard moves from `ONLINE` through
  `STALE` to `OFFLINE` at the configured boundaries while the seat lifecycle remains independent.
- Run old flat firmware beside upgraded envelope firmware with compatibility enabled:
  only `pico-data` is used, legacy telemetry identifies the old seat, and all sensors
  without an envelope remain compatibility-mode `ONLINE`.
- After legacy telemetry stays absent for the agreed observation period, disable flat
  compatibility and repeat envelope traffic plus one rejected flat message; then
  re-enable compatibility once to prove the retained parser branch supports rollback.

Record timings and sanitized captures in the change's verification notes. Physical
checks remain required even when software tests and firmware compilation pass.

### PUBACK timeout and backend recovery

1. Use a test seat and a real broker. Point the Pico at an MQTT test proxy reachable
   from its Wi-Fi network on TCP port 1883. Keep the backend and an independent
   `pico-data` subscriber connected directly to the broker. The
   [simulator broker test](../../pico-terminal-simulator/src/test/java/at/htl/smartseat/simulator/PahoBrokerIT.java)
   provides a proxy example. For a Pico run, bind the proxy to a reachable address
   and have it withhold just the selected packet's acknowledgment.
2. With DEBUG serial capture running, establish a working session, then trigger
   motion. Forward that QoS 1 publication to the broker. Record and withhold the
   matching broker-to-Pico `PUBACK` while forwarding other traffic and leaving the
   TCP connection open. Return GPIO to idle before the Pico reconnects.
3. Use serial uptime to compare queueing and the single motion acknowledgment timeout
   at the first controller check at or after five seconds. Verify from the proxy
   trace that the Pico initiated teardown. Forward ACKs on the replacement session
   and verify one fresh idle heartbeat with successful acknowledgment. Check the
   subscriber capture for replay of the expired motion.
4. Observe several idle and active intervals and compare broker messages with backend
   `lastSeenAt`. In a separate run, block the Pico's broker access until the seat's
   sensor health leaves `ONLINE`. Restore access and verify that a fresh message
   advances `lastSeenAt` and returns the sensor to `ONLINE` without power cycling.

## Automated tests without network control

Host tests compile the actual `main.cpp` controller with deterministic SDK boundary
replacements for time, GPIO, Wi-Fi and MQTT. No Pico SDK, real credentials, broker
or network interruption is needed. Only the test build uses these replacements.
The production firmware still uses the Pico SDK and background lwIP integration.

With a desktop C++17 compiler and CMake installed:

```text
cmake -S project/C_Pi_Movement/C_PI/tests -B project/C_Pi_Movement/C_PI/build-host -G Ninja -DCMAKE_CXX_COMPILER=g++
cmake --build project/C_Pi_Movement/C_PI/build-host
ctest --test-dir project/C_Pi_Movement/C_PI/build-host --output-on-failure
```

Omit `-G Ninja` and choose the installed desktop compiler when using a different
build tool. Do not select the ARM compiler for these host tests. Use `ctest -V`
with the same `--test-dir` to see individual scenario results.

CTest runs the controller scenarios at INFO and DEBUG and a separate regression
for missing configuration. Coverage includes connection deadlines, capped retries,
repeated MQTT recovery, QoS 1 payloads, motion and heartbeat timing, missing and late
ACKs, fresh input after queue rejection, deferred motion within a session, callback
cleanup, and diagnostics.

The SDK replacements model the installed lwIP guarantee that disconnect cancels
pending callbacks. They cannot establish radio behavior, real SDK callback timing,
USB serial behavior or broker delivery. The physical checklist above remains
necessary for those checks; a successful host test is not a physical outage test.

Backend `SensorLifecycleContractTest` connects the real ingestion and repository
code with a controlled clock and mocked persistence/socket boundaries. It verifies
70 seconds of five-second motion refreshes (including duplicates), unchanged start
time, one history interval, release at the exact inactivity deadline, and rejection
of stale retained input after a new consumer is created. It does not connect to a
real broker. GitHub Actions now runs backend tests and the host firmware tests on
push; firmware host tests use only synthetic test credentials.

Run the standalone dashboard logic tests from `project/quarkus-java` with:

```text
node --test src/test/js/frontend-logic.test.js
```
