# Wealth Service

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A backend for personal savings in EUR: Spring Boot 4, Java 25, PostgreSQL. One ledger writes every
balance change and its history in one database transaction.

## Concepts

| Term | Meaning |
| --- | --- |
| Account | Where the money is. `SAVINGS` or `INVESTMENT`. May go negative. |
| Bucket | What part of one account's money is for. Never below zero. |
| Goal | A target amount and optional date for a bucket. Marked as spent it is completed, and keeps up to 10 photos. |
| Valuation | The market value of an investment account on a date. |

Accounts and buckets are two views of the same money, never added together. Total saved is the sum
of account balances, allocated the sum of bucket balances, available cash the difference.

## Quickstart

Requires Java 25 and Docker.

```bash
docker compose up -d
API_DOCS_ENABLED=true CORS_ALLOWED_ORIGINS=http://localhost:3000 ./mvnw spring-boot:run
```

| Service | Address | Notes |
| --- | --- | --- |
| PostgreSQL 17 | `127.0.0.1:5432` | database `wealth`, user `wealth`, password `wealth_local` |
| Keycloak, about 20 s to start | <http://localhost:8180> | admin `admin` / `admin`; realm `wealth` from [`keycloak/`](keycloak/wealth-realm.json) with user `dev` / `dev`, public clients `wealth-dev` for development and `wealth-web` for apps |
| wealth-service | `:8080` | trusts the local Keycloak by default |
| Swagger UI | <http://localhost:8080/swagger-ui.html>, OpenAPI at `/api-docs` | with `API_DOCS_ENABLED=true` |

Get a token, which lasts one hour, and register:

```bash
TOKEN=$(curl -s -X POST localhost:8180/realms/wealth/protocol/openid-connect/token \
  -d grant_type=password -d client_id=wealth-dev \
  -d username=dev -d password=dev -d scope=openid \
  | python3 -c 'import sys, json; print(json.load(sys.stdin)["access_token"])')

curl -X POST localhost:8080/users/me -H "Authorization: Bearer $TOKEN"
curl localhost:8080/dashboard -H "Authorization: Bearer $TOKEN"
```

## Using another identity provider

Any OpenID Connect provider that issues JWT access tokens works: set `OIDC_ISSUER_URI` and
`OIDC_AUDIENCE`. On first login the service reads name and email from `userinfo`, so tokens need
the `openid` scope. It stores the email only if verified.

Apps sign in through a public PKCE client whose id goes in `OIDC_PUBLIC_CLIENT_ID`:

- access tokens carry `OIDC_AUDIENCE`;
- redirect URIs `<frontend origin>/callback` and `com.joaonogueira.wealth:/callback`;
- post-logout redirect URIs `<frontend origin>/` and `com.joaonogueira.wealth:/logout`;
- the frontend origin allowed for CORS, which Keycloak calls web origins, since the browser calls
  the provider's discovery, token, userinfo and revocation endpoints.

Providers that need an `audience` parameter on the authorize request, such as Auth0, are not
supported yet.

## Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql:///wealth` | JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `wealth` | Database user |
| `SPRING_DATASOURCE_PASSWORD` | `wealth_local` | Database password |
| `POOL_SIZE` | `10` | Hikari maximum pool size |
| `OIDC_ISSUER_URI` | `http://localhost:8180/realms/wealth` | OpenID Connect issuer |
| `OIDC_AUDIENCE` | `wealth-service` | Required `aud` claim |
| `OIDC_PUBLIC_CLIENT_ID` | `wealth-web` | Public PKCE client published at `GET /client-config`. Empty turns app login off. |
| `CORS_ALLOWED_ORIGINS` | empty | Comma-separated browser origins. Empty keeps CORS off. |
| `API_DOCS_ENABLED` | `false` | Swagger UI and `/api-docs` |
| `RECURRING_AUTO_*` | | See [Recurring movements](#recurring-movements). |

Defaults are for local development; in production set the database credentials, `OIDC_ISSUER_URI`,
`OIDC_AUDIENCE` and `OIDC_PUBLIC_CLIENT_ID`. Liquibase migrates the schema on startup and Hibernate
only validates it.

## API

Every endpoint needs a JWT access token except health, `/actuator/prometheus` and
`/client-config`. Every resource belongs to the caller; another user's ids answer as if they did
not exist. Errors are `application/problem+json`, with failing fields in `errors`. Swagger UI has
the request and response shapes.

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/client-config` | Issuer and public client id for apps; 404 when no client is set |
| `POST` | `/users/me` | Get or create the caller's user |
| `GET` | `/dashboard` | Totals, accounts, their buckets and open goals |
| `GET` | `/accounts` | Accounts with their buckets and open goals |
| `POST` | `/accounts` | Create an account |
| `PATCH` | `/accounts/{id}` | Rename or change the type |
| `POST` | `/buckets` | Create a bucket in an account |
| `PATCH` | `/buckets/{id}` | Rename, correct the amount, or move an empty bucket to another account |
| `DELETE` | `/buckets/{id}` | Archive an empty bucket |
| `POST` | `/goals` | Create a goal for a bucket |
| `PATCH` | `/goals/{id}` | Change the amount or date |
| `DELETE` | `/goals/{id}` | Delete a goal |
| `POST` | `/goals/{id}/completion` | Mark a goal as spent, optionally recording the expense |
| `DELETE` | `/goals/{id}/completion?on=` | Reopen a goal and reverse its expense |
| `GET` | `/goals/completed` | Completed goals, latest first, archived buckets included |
| `POST` | `/goals/{id}/photos` | Add a JPEG photo, as base64 |
| `GET` | `/goals/{id}/photos/{photoId}` | One photo with its bytes |
| `DELETE` | `/goals/{id}/photos/{photoId}` | Delete a photo |
| `GET` | `/transactions?page=0` | Transactions, newest first, 10 per page |
| `POST` | `/transactions` | Record a movement |
| `POST` | `/transactions/{id}/reversal` | Undo a transaction with a compensating one |
| `GET` | `/accounts/{id}/valuations?from=&to=` | Valuation history |
| `POST` | `/accounts/{id}/valuations` | Record a valuation |
| `GET` | `/v1/recurring` | List recurring movements |
| `POST` | `/v1/recurring` | Create a recurring movement |
| `PATCH` | `/v1/recurring/{id}` | Change a recurring movement |
| `DELETE` | `/v1/recurring/{id}` | Delete a recurring movement |
| `GET` | `/v1/recurring/due` | Occurrences waiting for confirmation |
| `POST` | `/v1/recurring/{id}/confirm` | Record the next occurrence |
| `POST` | `/v1/recurring/{id}/skip` | Skip the next occurrence |
| `GET` | `/v1/snapshot` | All of the caller's data with versions, for a device copy. Photos without their bytes |

### Fields for offline clients

All optional. Without them the API answers as before.

| Field | Where | Effect |
| --- | --- | --- |
| `id` | Every `POST` create | The record gets that id. A repeat with the same content answers 200 with the record, other content 409, another user's id 404. |
| `version` | `PATCH` accounts, buckets, goals, recurring | A stale version answers 409 whose body is the current record, not a problem. |
| `occurredAt` | Reversal body | Date of the compensating transaction. Default today. |
| `occurrenceOn` | Confirm and skip body | The occurrence to handle. A repeat answers 200 with the first result. |
| `asOf` | `PATCH /v1/recurring/{id}` | The day the schedule change was made; the next occurrence counts from it. Default today. |
| `X-Device-Id` header | Any request | A UUID kept on the movements the request creates. |

Full rules: [plan 3](docs/superpowers/plans/2026-12-05-plan-3-offline-sync.md#server-decisions).

## Transactions

Each side is an account, meaning its unallocated money, or a bucket, which implies its account;
never both. No origin is an income, no destination an expense, both a transfer.

| Operation | Origin | Destination |
| --- | --- | --- |
| Receive salary | none | account `Bank` |
| Allocate to `VWCE`, a bucket in `Bank` | account `Bank` | bucket `VWCE` |
| Release that allocation | bucket `VWCE` | account `Bank` |
| Pay a house expense | bucket `House` | none |
| Move cash between accounts | account `Bank` | account `XTB` |

```json
{
  "fromAccountId": "<Bank UUID>",
  "toBucketId": "<VWCE UUID>",
  "transactionAmount": 3000.00,
  "category": "INVESTMENT",
  "occurredAt": "2026-01-15",
  "description": "Monthly ETF allocation"
}
```

Categories: `HOUSE`, `EMERGENCY`, `CAR`, `INVESTMENT`, `OTHER`. The amount is positive with up
to 17 integer digits and 2 decimals. `occurredAt` cannot be in the future. `description` holds at
most 255 characters.

### Ledger rules

- Balances are `Account.currentAmount` and `Bucket.currentAmount`, `BigDecimal` with 2 decimals.
  Only the `Ledger` changes them; saving a `Transaction` through the repository moves no money.
- Transfers do not change total saved.
- A movement that would take a bucket below zero answers 400 and changes nothing. The `Ledger`,
  the entity and a database constraint all enforce it.
- Rows are locked with `FOR UPDATE NOWAIT`, accounts then buckets, each in UUID order. A row that
  is already locked rolls the movement back and answers 409 at once; the client retries.
  `@Version` stays as a second guard.

### Initial balances

Accounts and buckets accept an initial `currentAmount` on create. It records no transaction, so
don't also record it as income. A bucket's initial amount is an existing allocation and changes
no account balance.

### Corrections

| Action | Effect |
| --- | --- |
| `PATCH /buckets/{id}` with `currentAmount` | A correction, not a movement. No transaction, no account change, so only the allocated and available split moves. |
| `POST /transactions/{id}/reversal` | Records the mirror movement, linked through `reversalOf`, and keeps the original. Reversing twice, reversing a reversal, or reversing after a bucket in it was archived or moved answers 409. |
| `DELETE /buckets/{id}` | Only at zero balance, otherwise 409. The row stays so history still names it. It leaves the dashboard and listings with its open goals and is refused in new transactions; its completed goals stay in `GET /goals/completed`. No unarchive. |
| `PATCH /goals/{id}` | Omitted fields stay. `"goalObjective": null` removes the date. A goal cannot move to another bucket. |
| `DELETE /goals/{id}/completion` | Reverses the expense unless it was reversed already. Answers 409 when the bucket is archived. |

## Recurring movements

Same origin and destination rules as a transaction, plus `frequency` (`WEEKLY`, `MONTHLY`,
`YEARLY`), `day` (1 to 7 for weekly, 1 to 31 otherwise), `startsOn` and an optional `endsOn`.

- `CONFIRM` mode: due occurrences are listed in `GET /v1/recurring/due`. Confirm records one as a
  transaction, optionally with another amount or date. Skip drops it.
- `AUTO` mode: the service records due occurrences itself, hourly and at startup, in parallel by
  owner. An occurrence the ledger refuses stays pending and is listed in `GET /v1/recurring/due`
  with the ledger's message as `reason`. Movements the job records carry no device id.

| Setting | Default | Meaning |
| --- | --- | --- |
| `RECURRING_AUTO_CRON` | `0 0 * * * *` | When the job runs. `-` turns it off. The frontend contract tests need `*/5 * * * * *`. |
| `RECURRING_AUTO_WORKERS` | `4` | Owners recorded in parallel. Must be below `POOL_SIZE`, or startup fails. |
| `RECURRING_AUTO_ATTEMPTS` | `3` | Tries per recurring per day. |
| `RECURRING_AUTO_LEASE` | `PT15M` | How long a worker holds an owner. |

## Observability

- Actuator exposes `health`, `info`, `metrics` and `prometheus` under `/actuator`. Health, with
  `liveness` and `readiness` groups, and `/actuator/prometheus` need no token.
- `http.server.requests` has a percentile histogram.
- Every `wealth_*` series is registered at zero on startup. The domain meters are in
  `observability/WealthMetrics.java`:

  | Series | Type | Labels |
  | --- | --- | --- |
  | `wealth_transactions_total` | counter | `outcome` = `created`, `invalid`, `conflict` |
  | `wealth_transaction_duration_seconds` | histogram | `outcome` |
  | `wealth_dashboard_duration_seconds` | histogram | `result` = `ok`, `not_found`, `error` |
  | `wealth_dashboard_failures_total` | counter | `reason` = `not_found`, `error` |
  | `wealth_recurring_total` | counter | `operation` = `create`, `update`, `delete`, `confirm`, `skip`, `auto`; `result` as listed in `RecurringOperation` |
  | `wealth_recurring_auto_duration_seconds` | histogram | `result` = `ok`, `error` |
  | `wealth_stale_edits_total` | counter | `record` = `account`, `bucket`, `goal`, `recurring` |
  | `wealth_snapshot_duration_seconds` | histogram | `result` = `ok`, `not_found`, `error` |
  | `wealth_snapshot_rows` | histogram | none; rows in one snapshot, all lists together |

  `WealthMetricsPrometheusContractTests` pins these names and labels, since dashboards query them
  as raw PromQL and a rename empties a panel without an error. The Grafana dashboard lives in the
  homelab repository.
- The Docker image runs the OpenTelemetry Java agent. Configure it with the standard `OTEL_*`
  variables.

## Development

```bash
./mvnw verify                      # what CI runs; Docker must be running for Testcontainers
docker build -t wealth-service .
```

Tests use a throwaway PostgreSQL container. k6 load tests are in [`load-tests/`](load-tests/README.md).
See [CONTRIBUTING.md](CONTRIBUTING.md), and [SECURITY.md](SECURITY.md) to report a vulnerability.

## License

[MIT](LICENSE)
