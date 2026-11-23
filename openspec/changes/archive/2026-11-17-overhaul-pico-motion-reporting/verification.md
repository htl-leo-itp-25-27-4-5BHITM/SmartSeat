# Acceptance completion - 2026-11-17

The user confirmed that the remaining acceptance tests are done. All 12 tasks
are marked complete, including motion publication/broker tracing (2.2), console
diagnostics at INFO and DEBUG (3.1/3.2), integrated occupancy lifecycle (4.2),
and physical recovery/resubscription checks (4.3).

Completion is recorded from the user's confirmation. No new tests were run or
capture files reviewed by the assistant in this update. The records below retain
the earlier verification history and limitations at the time of those sessions.
# Apply verification — 2026-10-16

Implemented the backend contract, firmware controller/scheduler/logging, and operating guide.
Only tasks 1.1–1.3 and 4.1 are checked: the other tasks combine implementation
with physical/broker/serial acceptance checks that have not been performed.
Their code is present, but their full completion criteria remain pending.

## Verified locally

- Pico SDK 2.2.0 / ARM GCC 14.2.1, CMake + Ninja, Release, PICO_BOARD=pico2_w:
  build passed and produced C_PI.uf2 (670208 bytes).
- Backend clean test: 10 tests passed, zero failures/errors/skips. Covers strict
  motion/id validation, malformed/trailing JSON, legacy/mixed fields, retained
  rejection, acknowledgment and continued handling after invalid input, unknown
  seat with no mutation, repeated motion preserving interval start and refreshing
  timeout, and exactly one history interval after expiration/duplicate checks.
- Inspected installed SmallRye MQTT 4.29.0 source for MqttMessage retained flag
  and explicit acknowledgment. Rejections do not echo arbitrary payload data.
- Inspected SDK lwIP mqtt.c: disconnect detaches transport callbacks, cancels
  cyclic timer and clears pending requests; connect resets the reused client.
  Controller access and callbacks use the threadsafe background lwIP lock.
- Default refresh 5 s is below the seeded backend timeout of 35 s. Actual deployed
  timeout still needs operator confirmation because it is editable at runtime.

## Remaining acceptance evidence

No serial ports were reported by the local machine during this apply session.
No physical Pico, controlled Wi-Fi access point, or broker trace was available
for the specified checks. No device was flashed and no broker retained value
was modified. Software message-envelope tests are not a physical resubscription test.

Run every physical acceptance item in project/C_Pi_Movement/C_PI/README.md.
In particular, record Wi-Fi/broker attempt durations and capped delays; repeated
reconnects; active/inactive reconnection; an offline-only pulse; publication queue
and acknowledgment failures; INFO and DEBUG captures; end-to-end occupancy refresh
and expiration; and a new backend subscription after retained-topic cleanup.
Check tasks 2.1–3.2 and 4.2–4.3 only after their required evidence is available.

The unrelated .gitignore change present during the session was preserved.

## Hardware diagnosis follow-up

A physical Pico 2 W became available later in this session. BOOTSEL inspection
confirmed RP2350 A2, SDK 2.2.0 and a pico2_w Debug image. A diagnostic firmware
was loaded and verified successfully. With a bounded USB attachment wait, serial
capture reached startup, radio initialization, and station-mode enabled, then
stopped before Wi-Fi-attempt logging. Normal-mode serial access subsequently
blocked. USB-requested reboot did not produce an observable BOOTSEL transition.
Root cause is not yet confirmed. Added finer startup checkpoints and removed
the unconditional pre-connect cyw43_wifi_leave; this second build passes but
still needs loading and capture following a physical BOOTSEL entry. Acceptance
tasks remain unchecked. Earlier no-hardware notes describe the initial apply,
not the current device availability.

The second capture reached MQTT identity setup and then stalled at broker address
parsing. Inspection found local WLANConf.h using std::getenv for all configuration;
those host environment variables do not exist on the microcontroller. In an
IPv4-only lwIP build a null MQTT_SERVERV reaches ip4addr_aton and is dereferenced.
CMake now embeds the five local .env keys in ignored DeviceCredentials.h before
WLANConf.h is included. Verified all five generated definitions are present and
nonempty without printing their values. Firmware build passes. Added null/empty
required-config checks before radio startup and bounded USB attachment wait.
The corrected image still requires physical BOOTSEL flashing and a fresh capture.
No stack-size change was made; stack exhaustion was considered but not established.

## Corrected firmware tested on physical Pico

Loaded corrected .env-embedding firmware with picotool load -v; flash verification
passed. USB serial COM3 opened successfully. Captured startup through broker
address validation, MQTT allocation and the connection controller. Wi-Fi connected
at 8221 ms, MQTT connected at 8473 ms, and sensor input was reported inactive at
8475 ms. This confirms recovery from the null runtime environment configuration
startup fault. Motion publication and outage acceptance checks remain pending.

## 2026-10-19 — automated recovery and lifecycle verification

Current result: 7/12 tasks complete. Newly completed: 2.1, 2.3, 2.4 at the
controller boundary. Physical outage checks remain under 4.3 and are not replaced
by the new software evidence. No shared WLAN or broker was stopped or modified.

- Added an independent CMake/CTest host build that includes the actual main.cpp
  controller. SDK boundary doubles provide virtual time, sensor input, transport
  outcomes and callback cancellation. No duplicate state machine is tested.
- 14 controller scenarios pass at each of INFO and DEBUG, plus one missing-config
  startup regression: 29 passing scenario executions in 3 CTest executables.
- Verified Wi-Fi/MQTT attempt deadlines, single-attempt scheduling, immediate
  failures/authentication rejection, independently capped backoff/reset, current
  active/inactive reconnect, no offline GPIO collection/replay, no failed-payload
  replay, queue/ack failures, bounded in-flight requests and stale session outcomes.
- 100 MQTT disconnections/recoveries retain one client allocation and do not
  restart Wi-Fi. The disconnect double models the SDK cancellation contract;
  this does not prove real driver timing or physical resource use under an outage.
- Captured host log output distinguishes queue acceptance from broker ack and
  keeps 12 successful periodic refreshes quiet at INFO, visible at DEBUG. Tests
  check that synthetic Wi-Fi/broker credentials and network name are absent.
- Added three real-ingestion-to-repository contract tests using only mocked
  persistence, clock and websocket boundaries. Continuous five-second refreshes
  with duplicate delivery preserve start time for 70 seconds, produce no history
  until expiry, and produce exactly one interval at the last observation + 35 s.
  Invalid/unknown/legacy/retained observations do not extend occupancy. A new
  consumer rejects retained motion and still accepts fresh non-retained motion.
- Backend suite: 13 tests, zero failures/errors/skips. A first `clean test` attempt
  could not remove the dev jar held by the running backend; `test` succeeded after
  source compilation. The live backend was not stopped to force cleanup.
- Production pico2_w Debug SDK build passes. No new production firmware logic
  or credentials were changed in this follow-up; the existing device need not be
  reflashed for the tests. The GitHub Actions workflow now runs backend tests and
  the independent host tests. The hosted workflow itself was not dispatched here.

Remaining acceptance evidence: real broker trace proving retain/payload/refresh
and no falling-edge message (2.2); full serial captures covering retries/errors
and INFO/DEBUG continuous-motion operation (3.1/3.2); physical end-to-end occupancy
refresh and release (4.2); controlled physical outages and broker resubscription
(4.3). The user reports normal sending works but does not control the shared WLAN
or broker. These limitations are retained, rather than marking physical checks done.

