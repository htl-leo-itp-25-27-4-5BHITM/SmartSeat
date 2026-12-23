# Verification

Checked locally on 2026-12-23 with Docker images built from the working tree, PostgreSQL 16
and Mosquitto 2.0.20.

| Check | Result |
| --- | --- |
| Extended release check against the unchanged backend | Fails with `Timed out waiting for heartbeat after rejected database access`. Database readiness was healthy again, but no heartbeat was processed for 30 seconds |
| Backend test suite | 53 tests passed |
| Release check with the changed backend | Passed, including rejected and unresponsive database, broker outage, and start before the broker |
| Variant without discarding waiting messages | Fails with `Waiting motion changed occupancy after recovery` |
| Variant without the socket timeout | Fails with `No database operation reached the socket timeout` |
| Test-only `Error` in the handler, real broker, development mode with H2 | `/q/health/live` and `/q/health/group/mqtt` changed from 200 to 503, `/q/health/ready` stayed at 200 |

The check sends 162 messages in two rounds, with about 80 waiting at a time. The overflow at 128
waiting messages was not reached, so that behavior is still derived from the library source.

Not checked: the automatic container restart in Kubernetes, and the slowest history request with
production data against the 15-second limit.
