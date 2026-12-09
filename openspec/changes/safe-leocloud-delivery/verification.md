# Delivery verification

## GitHub and registry

GitHub blocked the merge when the status check failed. The restored checks
passed and the workflow published the tested application from `main`. See the
[blocked PR run](https://github.com/htl-leo-itp-25-27-4-5BHITM/SmartSeat/actions/runs/48253911711)
and the [verified publication](https://github.com/htl-leo-itp-25-27-4-5BHITM/SmartSeat/actions/runs/48254783215).

## Release controls

State tests cover stale candidates, concurrent triggers, resuming an interrupted
release, durable escalation, verified recovery and the initial cutover reservation.
In Minikube the authorized migration Job and approved image replacement
succeeded. Delivery credentials could not submit another image or workload
options. The delivery service account could not create Jobs, read the migration
Secret, or change workloads, storage or the namespace. With the broker stopped,
the executor held the next release and logged an operator escalation at the
deadline. It kept the candidate running.

## Production backup rehearsal

On 9 December 2026 a read-only dump of the LeoCloud PostgreSQL 16 database was
encrypted and written off-cluster. Restore into an isolated PostgreSQL instance
took about three seconds including database setup. The restored schema matched
the verified baseline. The restored backup had 316 completed history rows and one
active interval.

The pre-cutover safety image served known history after a failure in the last
migration rolled back the group to schema V1. After applying the production
migrations to the restored copy, the previously published application served
known history on schema V3. The catalog, history, account, configuration and
active timing fingerprints matched the original restore in both cases.
Both checks passed with flat-motion compatibility disabled, matching the
running production image and its deployment configuration.
The [published release record](https://github.com/htl-leo-itp-25-27-4-5BHITM/SmartSeat/actions/runs/48266180777/artifacts/16266015863)
contains the exact images used in a second successful restore rehearsal.
Short-lived LeoCloud registry probes pulled the candidate, both checkpoint
fallbacks, the migration bundle and the executor without starting SmartSeat.

## Supervised production cutover

On 9 December 2026 Daniel approved a ten-minute interruption and designated
Seat 2 for the heartbeat check. The first scaling request was rejected and the
verified V1 fallback became ready after eight seconds. PostgreSQL stayed at V1
for that recovery. After a successful retry, the V3 candidate became ready
34 seconds after the old app was quiesced.

The final encrypted backup captured 338 completed history rows. Data
fingerprints on the quiesced database matched before and after the migration,
including the active interval timing fields. Isolated restores of the final
backup verified the V1 fallback after a transaction rollback and both the
candidate and V3 fallback against committed schema V3. Production dashboard,
readiness and MQTT status returned HTTP 200. A fresh Seat 2 heartbeat arrived
without changing occupancy or the verified history baseline.

The app and migrator use separate new PostgreSQL credentials. The legacy
database owner's password was rotated. The old password was rejected and the
replacement worked. The external broker operator owns the MQTT credential
lifecycle. SmartSeat moved the existing broker credentials to a Kubernetes
Secret and verified the production subscription and Seat 2 heartbeat.

The supervised executor verified the production release. The runner has no
approved external route to its ClusterIP service. A delivery-token request
returned `deployment pending`, so unattended promotion remains disabled.

Daniel is the backup and recovery owner. The operating cadence is a manual
off-cluster backup weekly and before each production change, with an isolated
restore drill on the first Monday of each month.
