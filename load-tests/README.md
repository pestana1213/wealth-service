# k6 load tests

Load test for `POST /transactions` and `GET /dashboard`. `setup()` creates the users, accounts
and buckets before the measured scenarios start; it is not in the reported metrics. The write mix
follows the [transaction rules](../README.md#transactions).

## Running

From the repository root, then from this directory with [k6](https://grafana.com/docs/k6/latest/set-up/install-k6/):

```bash
docker compose up -d
./mvnw spring-boot:run
```

```bash
k6 run wealth-service.js
k6 run -e SHARED_USER=true -e RAMP_STAGES='25:30s,100:1m,200:1m,0:15s' wealth-service.js
```

Every setting is an `-e NAME=value` flag.

## Reading the results

The service locks rows with `FOR UPDATE NOWAIT` and answers 409 instead of waiting, so 409 is an
expected outcome and is counted apart from failures.

| Metric | Meaning | Threshold |
| --- | --- | --- |
| `transaction_duration` | `POST /transactions` latency | p95 below `WRITE_THRESHOLD_MS`, default 750 |
| `dashboard_duration` | `GET /dashboard` latency | p95 below `READ_THRESHOLD_MS`, default 500 |
| `http_req_duration` | Every request | p95 below the sum of both |
| `transactions_created` | 201 | |
| `transactions_conflict`, `conflict_rate` | 409, lock contention | rate below 0.15, none with `SHARED_USER=true` |
| `transactions_rejected` | 400 business validation; should stay near zero | |
| `transactions_failed`, `unexpected_responses` | Any other status | `unexpected_responses` count 0 |
| `iterations` | | count above 1, so a run that throws on every iteration fails |
| `checks` | | rate above 0.95 |

`http_req_failed` stays at 0% because `http.expectedStatuses(200, 201, 400, 409)` excludes those
outcomes. k6 2.x reads that list as exact statuses, not a range.

`transaction_duration` p95 is the headline number. If it rose while `transactions_created` held,
the service slowed under load. If `transactions_created` fell while `transactions_conflict` rose,
the extra load ended in 409s and the write path was not slower.

## Authentication

The test gets a token per user with the password grant, which the client in `CLIENT_ID` must
allow; the local `wealth-dev` client does. Providers without the password grant, such as Zitadel,
need the service pointed at a Keycloak. Local tokens last one hour, which caps the length of a run.

With `PROVISION_IDP_USERS=true`, `setup()` creates users `k6-<run id>-<n>` through the Keycloak
admin API, so every run starts from empty users. With `false`, it uses existing users
`<USER_PREFIX><n>` with password `USER_PASSWORD`.

| Env | Default | Notes |
| --- | --- | --- |
| `ISSUER` | `http://localhost:8180/realms/wealth` | Token endpoint comes from its discovery document |
| `TOKEN_URL` | from discovery | |
| `CLIENT_ID` | `wealth-dev` | |
| `CLIENT_SECRET` | empty | Only for confidential clients |
| `PROVISION_IDP_USERS` | `true` | |
| `KEYCLOAK_ADMIN_USER` | `admin` | In the `master` realm |
| `KEYCLOAK_ADMIN_PASSWORD` | `admin` | |
| `USER_PREFIX` | `k6-<run id>-` or `loadtest-` | |
| `USER_PASSWORD` | `loadtest` | |

## Settings

| Env | Default | Notes |
| --- | --- | --- |
| `BASE_URL` | `http://localhost:8080` | |
| `EXECUTOR` | `arrival` | `arrival`: fixed rate, open model. `vus`: fixed users, closed model. |
| `RAMP_STAGES` | `25:30s,100:1m,0:15s` | `rate:duration,...`; end with `0` or the run stays at peak during teardown |
| `DURATION` | `1m` | Middle stage when `RAMP_STAGES` is unset |
| `START_RATE` | `10` | |
| `MAX_VUS` | `300` | |
| `PRE_ALLOCATED_VUS` | `50` | VUs created up front; affects only startup |
| `READ_RATE` | `20` | Dashboard reads per second; `0` turns reads off |
| `THINK_TIME_MS` | `0` | |
| `NUM_USERS` | `200` | VU `n` uses user `(n - 1) % NUM_USERS` |
| `SHARED_USER` | `false` | Every VU writes to user 1, for maximum lock contention |
| `ACCOUNTS_PER_USER` | `2` | |
| `BUCKETS_PER_USER` | `3` | |
| `INITIAL_BALANCE` | `10000000` | |
| `TOP_UP_EVERY` | `25` | An `INCOME` every n iterations keeps balances above zero |
| `SETUP_TIMEOUT` | `5m` | |
| `W_INCOME`, `W_EXPENSE`, `W_ACCOUNT_TRANSFER`, `W_BUCKET_ALLOCATE`, `W_BUCKET_RELEASE` | `10`, `30`, `30`, `20`, `10` | Relative weights |

Each VU releases only what its own allocations put in a bucket, so a release never trips the 400
for a negative bucket.

## Load profiles

Use `arrival` for capacity: latency rising while throughput holds marks the ceiling. `vus` hides
saturation because users slow down with the service; use it for per-user latency. Rates from the
two executors are not comparable.

| Profile | Flags |
| --- | --- |
| Baseline, one user per VU | `-e NUM_USERS=500 -e RAMP_STAGES='25:30s,200:2m,400:2m,0:15s' -e MAX_VUS=600` |
| Contention | `-e SHARED_USER=true -e RAMP_STAGES='25:30s,100:1m,200:1m,0:15s'` |
| Heavy; p95 thresholds fail on purpose | `-e SHARED_USER=true -e RAMP_STAGES='50:30s,400:2m,800:2m,0:15s' -e MAX_VUS=1200 -e PRE_ALLOCATED_VUS=200` |
| Saturation | `-e SHARED_USER=true -e RAMP_STAGES='100:30s,400:2m,800:2m,1600:3m,0:15s' -e MAX_VUS=2500 -e PRE_ALLOCATED_VUS=400` |

For the saturation run, raise the last stage until `dropped_iterations` is non-zero or the service
stops holding the rate.

- k6 needs about `peak rate x p95 latency` VUs. Short of `MAX_VUS`, it drops iterations instead of
  slowing down. When `dropped_iterations` climbs, raise `MAX_VUS` before calling the service
  saturated.
- With `SHARED_USER=true`, `NUM_USERS` has no effect. Without it, raising load means raising
  `NUM_USERS`.
- Change one setting at a time.

## Running in Kubernetes

The scripts run in-cluster as a k6 `CronJob` against a separate database. On every push to `main`,
the pipeline regenerates the scripts ConfigMap in the homelab repository. To generate it yourself,
with no cluster access:

```bash
./render-configmap.py > /path/to/your/manifests/scripts-configmap.yaml
```

ConfigMap keys cannot hold `/`, so `lib/*.js` files are stored by file name, such as `api.js`, and
the CronJob's volume maps them back into `lib/`. The script refuses content a YAML block scalar cannot round-trip, so mounted
files match git byte for byte.

With the ConfigMap and a CronJob `wealth-loadtest-k6` in namespace `wealth-loadtest`:

```bash
kubectl create job --from=cronjob/wealth-loadtest-k6 k6-run -n wealth-loadtest
kubectl logs -f job/k6-run -n wealth-loadtest
```

Set the test settings in the CronJob's `env` block.
