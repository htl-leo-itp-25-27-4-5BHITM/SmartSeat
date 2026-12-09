# SmartSeat delivery

## GitHub

Set `SmartSeat required checks` as a required GitHub Actions status check for pull
requests into `main`. Require pull requests and disallow bypass for the identities
used to verify the rule. Use a disposable pull request to make a frontend or
OpenSpec check fail, confirm GitHub reports the merge as blocked, then repair or
close the pull request. The workflow publishes from a successful push to `main`
and records the verified commit, image digest and image ID in the
`smartseat-release` artifact. The release starts with production deployment pending.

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
with `apply` to install the application manifest. Its Deployment runs one
app pod with `Recreate`. The app uses the existing database service and storage.

## Verification and recovery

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
