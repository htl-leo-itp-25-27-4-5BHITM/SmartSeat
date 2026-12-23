# SmartSeat delivery

## GitHub

Set `SmartSeat required checks` as a required GitHub Actions status check for pull
requests into `main`. Require pull requests and disallow bypass for the identities
used to verify the rule. Use a disposable pull request to make a frontend or
OpenSpec check fail, confirm GitHub reports the merge as blocked, then repair or
close the pull request. The workflow summary lists selected and skipped jobs and
the reason for each decision. Unknown inputs and shared CI changes select the
full suite. An unsuccessful selection or an unsuccessful selected job blocks
the required status.

On a push to `main`, changes to release inputs and full fallback runs publish
after the required checks and production validation pass. Production validation
includes the database and recovery rehearsals and the MQTT and WebSocket smoke
test. Documentation-only and OpenSpec-only pushes skip publishing. The workflow
records the verified commit, image digest and image ID in the
`smartseat-release` artifact. The artifact includes the checked migration bundle,
executor and pre-cutover fallback digests. The release starts with production
deployment pending.

For GitHub Actions delivery, create the `production` environment and restrict
its deployment branches to `main`. Set `SMARTSEAT_DELIVERY_TOKEN` as an
environment secret using the delivery credential from `smartseat-executor-auth`.
Set the repository variable `SMARTSEAT_RELEASE_ORIGIN` to the approved HTTPS
origin that routes `/release` to the production executor. Use the `executor`
digest from the published release artifact to install the version that supports
activation. The GitHub job can check the route and credential while unattended
delivery is still disabled. Enable unattended delivery after confirming that
the runner reaches the executor with the restricted credential.

The LeoCloud job sends the exact image digest published by the preceding job.
The operator still approves each digest and its schema in the release catalog.
After adding a published digest to the catalog, rerun the `LeoCloud production
release` job. This reuses the publication from the original run. The job summary
records verification, a stale release skip, or the reason delivery is pending
or failed. The original `smartseat-release` artifact remains the publication
record for supervised deployment.

## PostgreSQL

Rehearse the upgrade on a restored copy and retain evidence of the original
database, schema inventory, volume, owner and effective app configuration before
cutover. The migration and runtime identities use separate PostgreSQL roles.
Provision them through the database operator and transfer ownership of the
verified application schema and tables with `project/quarkus-java/db/roles.sql`.
Use an operator connection targeting the restored SmartSeat database. The script
expects `migration_role` and `runtime_role` psql variables.

Build the migration image from `project/quarkus-java/db`. Supply
`SMARTSEAT_DB_URL`, `SMARTSEAT_MIGRATION_USER` and
`SMARTSEAT_MIGRATION_PASSWORD` in its execution environment. Run
`baseline-legacy` explicitly on the verified legacy database, then `migrate`.
On an empty database start with `migrate`. Flyway records its history in
`smartseat_migrations` and applies pending migrations as a group. A legacy schema
inventory mismatch stops baselining or the first migration.

`mvn -B -f db/pom.xml package` and `bash db/verify.sh` from
`project/quarkus-java` rehearse bootstrap, divergent schema rejection, role
handoff and rollback against PostgreSQL 16.

Take and restore an encrypted backup using the operator's backup location and
passphrase file. Run the restore only in an isolated Docker environment. Supply
the published migration and app digests and, to rehearse a failed migration, the
pre-cutover fallback image. The rehearsal compares data fingerprints and checks
one historical result from the restored database. Set
`SMARTSEAT_SENSOR_ACCEPT_FLAT_MOTION=true` to rehearse a deployment that uses
legacy flat-motion compatibility.

```sh
bash deployment/leocloud/backup.sh "$CONTEXT" "$NAMESPACE" "$BACKUP_DIR" "$BACKUP_KEY_FILE"
bash deployment/leocloud/rehearse-restore.sh "$ENCRYPTED_BACKUP" "$BACKUP_KEY_FILE" \
  "$IMAGE_DIGEST" "$MIGRATOR_DIGEST" "$PRE_CUTOVER_FALLBACK_DIGEST"
```

## LeoCloud application

An operator selects the actual kubeconfig context, namespace, dashboard hostname,
Ingress class and approved image digest. Before applying the app manifest, supply
these resources in that namespace.

| Resource | Required keys or purpose |
| --- | --- |
| ConfigMap `smartseat-runtime` | `db-url`, `mqtt-host`, `mqtt-port`, `accept-flat-motion` |
| Secret `smartseat-database` | `username` and `password` for the runtime role |
| Secret `smartseat-mqtt` | `username` and `password` for the app subscription |
| Secret `smartseat-registry` | Registry pull access for the approved app image |
| Secret `smartseat-ingress-tls` | TLS certificate and key for the dashboard hostname |

```sh
node deployment/leocloud/app.mjs render "$CONTEXT" "$NAMESPACE" "$IMAGE_DIGEST" "$HOSTNAME" "$INGRESS_CLASS"
```

Once the cutover prerequisites are met, the operator can use the same arguments
with `apply` to install the application manifest. It uses the existing
`smartseat-app`, `smartseat-service`, and `smartseat-ingress` names. Verify the
existing ingress and TLS settings before applying. After reserving the cutover,
quiesce the reset-enabled app and remove any stale `rollingUpdate` options when
changing to `Recreate`. Keep the database workload and its storage in place.

## Release executor

Install `executor.yaml` using the pinned executor image in place of
`__EXECUTOR_IMAGE__`. Select the context and namespace explicitly. The
executor Service starts as ClusterIP. Use an authenticated operator connection
for port forwarding and only expose it to CI over an approved TLS route after
the supervised cutover. Its service account can read and patch the named
application Deployment. Delivery callers get an HTTP credential and select a
digest from the operator-owned release catalog.

On LeoCloud, apply `executor-ingress.yaml` in the SmartSeat namespace. LeoCloud
terminates TLS for the assigned hostname. This Ingress routes only the exact
`/release` path to the executor. Use the cluster connection for `/cutover`.

| Resource | Required keys or content |
| --- | --- |
| ConfigMap `smartseat-executor-settings` | `SMARTSEAT_RELEASE_REPOSITORY`, `SMARTSEAT_RELEASE_WINDOW_SECONDS`, `SMARTSEAT_RELEASE_SMOKE_ARGUMENTS` |
| ConfigMap `smartseat-approved-releases` | `releases.json` containing records with `commit`, `image`, numeric `schema`, and `rehearsed` after verification |
| Secret `smartseat-executor-auth` | Distinct `SMARTSEAT_OPERATOR_TOKEN` and `SMARTSEAT_DELIVERY_TOKEN`; an optional read-only `SMARTSEAT_APPROVAL_READ_TOKEN` for GitHub API calls |
| Secret `smartseat-migration` | `username` and `password` for the migration role. Supply it to the operator's migration Job |

`SMARTSEAT_RELEASE_SMOKE_ARGUMENTS` is a JSON array containing the six string
arguments shown below for `verify.mjs`. Promote only records from successful
protected-`main` release artifacts. The executor checks protected branch
ancestry and accepts only single-container `Recreate` image replacements.

Both routine and supervised requests use `POST /release` with
`{"image":"<approved immutable reference>"}`. Use `GET /release` for status.
The executor holds one file lock on its PVC and persists transitions before
changing the app. A pending or interrupted release holds later requests.
The deadline produces a durable `escalated` status and an
`operator-action-required` log event. Send that event to the designated operator
through the team's alerting system.

For the first cutover, the operator reserves the shared record with
`POST /cutover` and action `reserve`. The plan supplies `candidate`,
`preFallback`, `postFallback`, `migrator`, `backupSha256`, `restoreVerified`,
`recoveryOperator`, `approvedStart`, `approvedEnd` and `windowSeconds`.
Each app record includes a commit, immutable image reference, schema version,
and rehearsal flag. Wait for `cutover reserved` before quiescing the app.
The operator then takes the final backup and runs the separate migration Job:

```sh
node deployment/leocloud/migration-job.mjs baseline-legacy "$MIGRATOR_DIGEST" "$NAMESPACE" |
  kubectl --context "$CONTEXT" --namespace "$NAMESPACE" create -f -
node deployment/leocloud/migration-job.mjs migrate "$MIGRATOR_DIGEST" "$NAMESPACE" |
  kubectl --context "$CONTEXT" --namespace "$NAMESPACE" create -f -
```

Wait for the first Job before starting the second. Record the observed schema
checkpoint after the migration, then deploy the compatible app image. Submit
action `finish` with its `image` and confirmed numeric `schema` to
`POST /cutover`. The executor checks the running digest and smoke results before
completing the cutover. A recovered fallback records recovery. Successful first
verification keeps unattended release disabled until its access and recovery
rehearsal has been approved.

After confirming the restricted TLS route and rehearsed recovery, use the
operator credential over the operator connection to send
`{"action":"enable-unattended"}` to `POST /cutover`. The executor requires a
verified supervised cutover with a rehearsed deployed image and no active
release. Check `unattendedEnabled` using `GET /release`. The delivery credential
only needs `GET` and `POST` on `/release`.

For a later schema upgrade, use the same operator reservation. The
`preFallback` must match the verified deployment. The same image may also be
the `postFallback` after an isolated restore proves that it runs against the
new schema. Rehearse the current image and candidate with the new migrator on
a backup containing the existing Flyway history. Only use `migrate` for the
production upgrade. Confirm the schema after the Job and submit `finish` with
the observed schema and running image, including when recovering a fallback.

## Verification and recovery

Kubernetes restarts the application container if `/q/health/live` fails. This happens
if the sensor consumer has stopped for good, which the check reports as
`pico-data consumer`. After the restart, seats show `UNKNOWN` sensor health until their
sensors report again, or `ONLINE` with `accept-flat-motion=true`. Inspect the log of the previous container for the cause:

```sh
kubectl --context "$CONTEXT" --namespace "$NAMESPACE" logs deployment/smartseat-app --previous
```

Broker and database outages do not cause a restart. A failing `/q/health/group/mqtt`
with healthy liveness points to the broker, and a failing `/q/health/ready` to the
database.

Use the approved dedicated idle test device. Its only traffic during verification
should be envelope heartbeats for its assigned seat on `pico-data`. The known
historical result should be for a closed date.

```sh
node deployment/leocloud/verify.mjs "$ORIGIN" "$HISTORY_DATE" "$KNOWN_SEAT_ID" "$EXPECTED_COUNT" "$TEST_SEAT_ID" "$WAIT_SECONDS"
```

Exit 0 records a healthy result. Exit 1 reports an app, Ingress, or data
verification failure. Exit 3 reports verification pending. The operator must hold
further promotion and record a verification or recovery result. Missing heartbeat
evidence alone does not justify reverting the app.

Before production quiescence, verify a pullable fallback digest and safe
configuration for each schema checkpoint. Record the approved interruption limit,
recovery operator, off-cluster backup, restore timing and data verification.
With a failed cutover, check the actual schema before selecting its rehearsed
fallback. Database restoration is a separate operator decision that can discard
writes committed after the backup.
