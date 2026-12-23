# Verification

Checked on 2026-12-23 with one Pico 2 W, SDK 2.2.0 and release builds, connected to the real broker.
Test-only builds dropped all network frames on command while the Wi-Fi link stayed up.

| Check | Result |
| --- | --- |
| All frames dropped for more than five minutes | First Wi-Fi rejoin after 22 seconds, four rejoins in total, restart after 300 seconds, next start logged `no-broker-response`, acknowledged publication 6 seconds later |
| Controller loop blocked | Restart after 16 seconds, next start logged `firmware-hang`, back online |
| Frames dropped until the rejoin, then allowed, 20 times | Recovered every time without a restart or failed connection start, but between 3 and 35 seconds after the rejoin |
| Frames dropped for 40 seconds, 9 times, after the fix below | Acknowledged publication about 3 seconds after every rejoin |
| Final release firmware | Contains no test code. Ran for 50 seconds with one session and no warnings |

The slow recoveries came from the firmware. A packet trace showed that TCP connected but the MQTT
`CONNECT` was never sent. Gracefully closed dead connections kept their unacknowledged data in the
4000-byte lwIP heap. The firmware now aborts such connections and uses a 16000-byte heap. A new
client identifier for each attempt did not help and was not adopted.

The five-minute outage, the blocked loop and the 20 repetitions ran before this fix.

Not checked: restart of the access point, restart of the broker, the earlier firmware during a real
outage, and seven days of operation at the real location. Whether the heap problem contributed to
the original outages is unknown.
