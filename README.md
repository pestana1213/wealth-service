# Wealth Service

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A small, opinionated backend for tracking personal savings in EUR: where the
money is (accounts), what it is for (buckets), how far each purpose is from
its target (goals), and how it moves (transactions, including recurring ones).

It is built with Spring Boot 4, Java 25 and PostgreSQL. It cares mostly about
getting money right: every balance change goes through a single ledger that
locks rows in a fixed order, applies the arithmetic and writes the history in
one database transaction.

## Concepts

- **User**: created on first login from the identity provider's profile.
- **Account**: where the money is (bank, broker, cash). Type `SAVINGS` or
  `INVESTMENT`. An account may go negative (overdraft, credit card).
- **Bucket**: what part of an account's money is for (house, emergency fund,
  car, an ETF). A bucket belongs to exactly one account and can never go below
  zero.
- **Goal**: a target amount and optional date for a bucket.
- **Transaction**: a movement of a positive amount, with a category, a date and
  a description.
- **Recurring**: a schedule that produces transactions (weekly, monthly or
  yearly).
- **Valuation**: the market value of an investment account on a given date.

Accounts and buckets are two views of the same money; they are never added
together.

- **Total saved**: sum of the account balances.
- **Allocated**: sum of the bucket balances.
- **Available cash**: total saved minus allocated.

## Quickstart

Requirements: Java 25 and Docker.

**1. Start PostgreSQL and Keycloak.**

```bash
docker compose up -d
```

This starts:

- PostgreSQL 17 on `127.0.0.1:5432`, with database, user and password
  `wealth` / `wealth` / `wealth_local`.
- Keycloak on <http://localhost:8180> (admin console: `admin` / `admin`),
  with a `wealth` realm imported from [`keycloak/`](keycloak/wealth-realm.json):
  public clients `wealth-dev` (development) and `wealth-web` (apps), and a user `dev` / `dev`.

Keycloak takes about 20 seconds to start.

**2. Run the service.**

```bash
API_DOCS_ENABLED=true CORS_ALLOWED_ORIGINS=http://localhost:3000 ./mvnw spring-boot:run
```

`CORS_ALLOWED_ORIGINS=http://localhost:3000` lets the browser frontend running
on that origin call the API; see the frontend repository (link to be added
when it is published) to run it.

The service listens on `:8080`. By default it trusts tokens from the local
Keycloak, so no configuration is needed. With `API_DOCS_ENABLED=true`, Swagger
UI is at <http://localhost:8080/swagger-ui.html> and the OpenAPI document at
`/api-docs`.

**3. Get a token and register.**

```bash
TOKEN=$(curl -s -X POST localhost:8180/realms/wealth/protocol/openid-connect/token \
  -d grant_type=password -d client_id=wealth-dev \
  -d username=dev -d password=dev -d scope=openid \
  | python3 -c 'import sys, json; print(json.load(sys.stdin)["access_token"])')

curl -X POST localhost:8080/users/me -H "Authorization: Bearer $TOKEN"
curl localhost:8080/dashboard -H "Authorization: Bearer $TOKEN"
```

`POST /users/me` creates your local user on the first call and returns it on
later calls. Tokens last one hour.

### Using another identity provider

Every endpoint except health and metrics requires a JWT access token. The
service validates tokens against the provider's discovery document and, on
first login, reads the user's name and verified email from its `userinfo`
endpoint. Any OpenID Connect provider that issues JWT access tokens works:
Keycloak, Zitadel, Auth0, Authentik, Okta and so on. Point the service at it
with:

```bash
export OIDC_ISSUER_URI=https://your-idp.example.com
export OIDC_AUDIENCE=<audience your access tokens carry>
```

Tokens must carry the `openid` scope so that `userinfo` answers, and only a
verified email is stored.

Apps (the web frontend and the Android app) sign in through a public client
that uses PKCE. Create one in your provider and set `OIDC_PUBLIC_CLIENT_ID` to
its id. Its access tokens must carry `OIDC_AUDIENCE`, its redirect URIs are
`<frontend origin>/callback` and `com.joaonogueira.wealth:/callback`, and its
post-logout redirect URIs are `<frontend origin>/` and
`com.joaonogueira.wealth:/logout`. The provider must also allow the frontend
origin for CORS (Keycloak calls these web origins), because the browser calls
its discovery, token, userinfo and revocation endpoints directly. Providers
that need an `audience` parameter on the authorize request (for example Auth0)
are not supported yet.

## Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql:///wealth` | JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `wealth` | Database user |
| `SPRING_DATASOURCE_PASSWORD` | `wealth_local` | Database password; always set it outside local development |
| `POOL_SIZE` | `10` | Hikari maximum pool size |
| `OIDC_ISSUER_URI` | `http://localhost:8180/realms/wealth` | OpenID Connect issuer URL |
| `OIDC_AUDIENCE` | `wealth-service` | Required `aud` claim of access tokens |
| `API_DOCS_ENABLED` | `false` | Enables Swagger UI and `/api-docs` |
| `CORS_ALLOWED_ORIGINS` | empty | Comma-separated browser origins allowed to call the API (for example `https://app.example,http://localhost:3000`). Empty keeps CORS off. |
| `OIDC_PUBLIC_CLIENT_ID` | `wealth-web` | Public PKCE client that apps use to sign in, published with the issuer at `GET /client-config`. A server pointed at another identity provider must set it to a public PKCE client that exists there, or set it empty to turn app login off. |

The schema is created and migrated by Liquibase on startup; Hibernate only
validates it. The defaults are for local development; in production always set
the database credentials, `OIDC_ISSUER_URI` and `OIDC_AUDIENCE`.

## API overview

Every resource belongs to the authenticated user; IDs that belong to someone
else behave as if they did not exist. Errors are returned as
`application/problem+json`, with the offending fields in `errors` for
validation failures.

| Method | Path | Description |
| --- | --- | --- |
| `POST` | `/users/me` | Get or create the caller's user |
| `GET` | `/dashboard` | Totals, accounts, their buckets and goals |
| `GET` | `/accounts` | Accounts with their buckets and goals |
| `POST` | `/accounts` | Create an account |
| `PATCH` | `/accounts/{id}` | Rename or change the type |
| `POST` | `/buckets` | Create a bucket in an account |
| `PATCH` | `/buckets/{id}` | Rename or correct the allocated amount |
| `DELETE` | `/buckets/{id}` | Archive an empty bucket |
| `POST` | `/goals` | Create a goal for a bucket |
| `PATCH` | `/goals/{id}` | Change the amount or date |
| `DELETE` | `/goals/{id}` | Delete a goal |
| `GET` | `/transactions?page=0` | Transactions, newest first |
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

Swagger UI has the full request and response shapes.

## Transactions

A transaction has an origin and a destination. Each side is either an
**account** (money not allocated to any bucket) or a **bucket** (which implies
the bucket's account), never both.

- No origin is an **income**.
- No destination is an **expense**.
- Both sides make a **transfer**.

| Operation | Origin | Destination |
| --- | --- | --- |
| Receive salary | — | account `Bank` |
| Allocate €3,000 to `VWCE` (a bucket in `Bank`) | account `Bank` | bucket `VWCE` |
| Release that allocation | bucket `VWCE` | account `Bank` |
| Pay a house expense | bucket `House` | — |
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

Categories are `HOUSE`, `EMERGENCY`, `CAR`, `INVESTMENT` and `OTHER`. The amount
is positive with up to 17 integer digits and two decimal places, `occurredAt`
cannot be in the future, and `description` is limited to 255 characters.

### Ledger rules

- Balances live in `Account.currentAmount` and `Bucket.currentAmount` as
  `BigDecimal` with two decimal places, and change only through the `Ledger`.
  Saving a `Transaction` through the repository does not move money.
- Transfers do not change the total saved.
- An account may go negative; a bucket may not. A movement that would take a
  bucket below zero returns `400` and changes nothing. The rule is enforced in
  the `Ledger`, on the entity and by a database constraint.
- Rows are locked with `FOR UPDATE NOWAIT`, accounts first and then buckets,
  each in UUID order. If any row is already locked, the movement rolls back and
  returns `409 Conflict` immediately instead of waiting. The client is expected
  to retry. `@Version` stays as an extra guard.

### Initial balances

Accounts and buckets accept an initial `currentAmount` on creation, so you can
start from today's balances without importing your whole history. Setting it
creates no transaction, so do not also record it as income. A bucket's initial
amount is an existing allocation and does not change any account balance.

### Corrections

- **Bucket amount** (`PATCH /buckets/{id}`): a correction, not a movement. It
  creates no transaction and does not touch account balances, so only the split
  between allocated and available cash changes.
- **Reversal** (`POST /transactions/{id}/reversal`): creates a compensating
  transaction dated today, with origin and destination swapped, linked to the
  original through `reversalOf`. The original is kept, so the history shows both
  the mistake and the correction. Reversing twice, or reversing a reversal,
  returns `409`.
- **Archiving a bucket** (`DELETE /buckets/{id}`): only allowed at zero balance,
  otherwise `409`. The row is kept so history still names it. It leaves the
  dashboard and listings, takes its goals with it, and is rejected in new
  transactions. There is no unarchive.
- **Goals** (`PATCH /goals/{id}`): omitted fields stay unchanged, and
  `"goalObjective": null` removes the date. A goal cannot move to another
  bucket.

## Recurring movements

A recurring movement has the same origin and destination rules as a
transaction, plus a `frequency` (`WEEKLY`, `MONTHLY`, `YEARLY`), a `day` (1–7
for weekly, 1–31 otherwise), a `startsOn` date and an optional `endsOn`.

In `CONFIRM` mode, due occurrences appear in `GET /v1/recurring/due`. Each one
is either confirmed, which records it as a transaction (optionally with a
different amount or date), or skipped.

In `AUTO` mode the service records due occurrences itself, every hour and at
startup. An occurrence the ledger refuses stays pending and is listed in
`GET /v1/recurring/due` with the ledger's message as `reason`. The job retries
it up to 3 times a day.

| Setting | Default | Meaning |
| --- | --- | --- |
| `RECURRING_AUTO_CRON` | `0 0 * * * *` | When the job runs. `-` turns it off. The contract tests need `*/5 * * * * *`. |
| `RECURRING_AUTO_WORKERS` | `4` | Owners recorded in parallel. Must be below the connection pool size. |
| `RECURRING_AUTO_ATTEMPTS` | `3` | Tries per recurring per day. |
| `RECURRING_AUTO_LEASE` | `PT15M` | How long a worker holds an owner. |

## Observability

- Actuator exposes `health`, `info`, `metrics` and `prometheus` under
  `/actuator`. Health (with `liveness` and `readiness` groups) and
  `/actuator/prometheus` are unauthenticated.
- `http.server.requests` records every request with a percentile histogram.
  The service adds these domain meters (`observability/WealthMetrics.java`):

  | Series | Type | Labels |
  | --- | --- | --- |
  | `wealth_transactions_total` | counter | `outcome` = `created`, `invalid`, `conflict` |
  | `wealth_transaction_duration_seconds` | histogram | `outcome` |
  | `wealth_dashboard_duration_seconds` | histogram | `result` = `ok`, `not_found`, `error` |
  | `wealth_dashboard_failures_total` | counter | `reason` = `not_found`, `error` |
  | `wealth_recurring_total` | counter | `operation`, `result` |
  | `wealth_recurring_auto_duration_seconds` | histogram | `result` = `ok`, `error` |
  | `wealth_stale_edits_total` | counter | `record` = `account`, `bucket`, `goal`, `recurring` |
  | `wealth_snapshot_duration_seconds` | histogram | `result` = `ok`, `not_found`, `error` |
  | `wealth_snapshot_rows` | histogram | none: rows in one snapshot, all lists together |

  `WealthMetricsPrometheusContractTests` pins these names and labels, because
  dashboards query them as raw PromQL and a rename would empty a panel
  silently. The Grafana dashboard that reads them lives in the homelab
  repository, not here.
- The Docker image ships with the OpenTelemetry Java agent; configure it with
  the standard `OTEL_*` environment variables.

## Development

```bash
./mvnw verify
```

Tests run against a throwaway PostgreSQL container through Testcontainers, so
Docker must be running. k6 load tests live in [`load-tests/`](load-tests/README.md).

The Docker image is built from the `Dockerfile`:

```bash
docker build -t wealth-service .
```

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). To report a vulnerability, see
[SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE)
