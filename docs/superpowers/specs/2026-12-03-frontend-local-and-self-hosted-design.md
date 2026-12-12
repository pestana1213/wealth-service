# Wealth frontend: local mode, self-hosted mode, open source

Date: 2026-12-03
Status: approved and built; plans 1 and 2 merged by 2026-12-05. Sign-in without an OIDC provider:
`2026-12-05-sign-in-choice-design.md`. Sync with a server: `2026-12-05-offline-sync-design.md`.

## Goals

1. A public frontend repo with no personal infrastructure in it.
2. One static, installable PWA, packaged for Android by Capacitor, with no server of its own.
3. A first-launch choice between local and self-hosted, changeable in Settings.
4. Local mode refuses what the server refuses, for the same reason, checked by shared test scenarios.
5. Local data that lasts: SQLite on Android and in the browser, persistent storage on the web, and
   an export file the person controls.
6. A data shape ready for sync: device-made ids, append-only history, soft deletes, balances
   rebuildable from history.
7. English UI by default, Portuguese as a translation, strings in catalogs.

Non-goals: sync, export from self-hosted mode (server backups cover it), iOS, multiple currencies,
several profiles per device, automatic backups, push notifications.

Anti-goals: local data lost without a warning and an export offer; local and server rules that
disagree; homelab hostnames, client ids or GitOps steps in the public repo; screens that know the
mode, other than the picker, Settings and backup screens.

## Starting point

React 19 and TypeScript on vinext, Capacitor 8, about 9k lines, Portuguese only. All data access
went through `request()` in `lib/api.ts`, called from `lib/use-wealth.ts` with 23 distinct calls.
The web build had server routes for a Zitadel login with a client secret and an `/api/wealth/*`
proxy. The service had no CORS. No secrets were ever committed.

## Decisions

| Decision | Reason |
| --- | --- |
| A typed `WealthStore` with `HttpStore` and `LocalStore` | Typed calls in one file; sync sits behind the same interface. A fake server behind `request()` would route on URL strings, and always-local would need sync now. |
| One static PWA everywhere, browser PKCE login | Self-hosters run one server, not two. The token sits in browser storage, so a strict CSP limits script injection. |
| New public repo `wealth-frontend-public`, fresh history | The private repo stays as it is. `ZITADEL_*` becomes `OIDC_*`. |
| Android id `com.joaonogueira.wealth` stays | It is also the login callback scheme, and it is not infrastructure. |
| nginx serves the build with `script-src 'self'` and `connect-src 'self'` plus the server and provider | Strict CSP for a token in browser storage. |
| The person types only the server URL | The service publishes `GET /client-config` with the issuer and `OIDC_PUBLIC_CLIENT_ID`. |
| Mode saved as `wealth:mode`; switching never deletes local data | Going back to local finds it untouched. |
| `@capacitor-community/sqlite` on Android and the web, via `jeep-sqlite` | One API, schema and query set. |
| One SQLite transaction per store method; a Web Lock lets one tab write | Other tabs show "open in another tab" and reload on a BroadcastChannel message. |
| Local schema mirrors the service tables, with `schema_version` and migrations on open | |
| UUIDv7 ids, `created_at`, `updated_at`, `deleted_at` on every row; `meta.device_id` | Sortable ids unique across devices; soft deletes for sync. |
| Money as integer cents | The service uses `NUMERIC(19,2)`, so cents are exact. |
| Every direct balance set also writes a `balance_adjustments` row | Cached balance always equals adjustments plus transactions, so sync can exchange history. The three sets are account and bucket opening amounts and `PATCH /buckets/{id}` with `currentAmount`. |
| Errors are `ApiError` with status 400, 404 or 409 and an RFC 9457 body in both stores | Screens and `withRetry` stay unchanged. Local messages are translation keys. |
| Parity scenarios in `test/scenarios/*.json` run against `LocalStore` in unit tests and against a real service in a separate CI job | Every local rule has a scenario, refusals included. A rule change edits the scenario first. |
| Export `wealth-backup-YYYY-MM-DD.json` with every table, soft-deleted rows included | Import, local mode only, checks format and version, previews, then replaces the data in one transaction. Merging is sync's job. |
| Backup nudge after 30 days without an export, once there is data | |
| `navigator.storage.persist()` when local mode is chosen | Settings warns when storage is not persistent. |
| Typed catalogs `lib/i18n/en.ts` and `pt.ts`, `en.ts` defines the keys, no i18n library | A missing key fails typecheck. Language from `navigator.language`, English fallback, Settings override. |

## Rules ported to `LocalStore`

From the service code: `Ledger`, `CreateTransactionAction`, `ReverseTransactionAction`, the bucket
and valuation actions, `GetDashboardAction` and `recurring/entity/Recurring.java`. Points that are
easy to miss:

- Both sides in one account move only bucket balances; both in one bucket do nothing.
- Reversal is dated today, described "Reversal of {id}", refused when a bucket in it was archived
  or moved.
- Archiving is idempotent and needs a zero balance; so does moving a bucket. Editing an archived
  bucket or adding a goal to it answers 409.
- Valuations only on `INVESTMENT` accounts, one per date. `invested` is the balance minus net
  inflow after `valuedAt`. Market value is valuation plus balance minus invested, or the balance
  without a valuation.
- Dashboard orders accounts and buckets by name, goals by nearest deadline.
- Recurring: weekly day 1 is Monday, the day clamps to the month's end, yearly takes its month from
  `startsOn`. A schedule change recomputes from max(today, `nextOn`). Locally, AUTO occurrences due
  up to today are recorded on open and on return to the foreground.

## Open items

- `/client-config` will also say whether the server uses a password instead of OIDC; see
  `2026-12-05-sign-in-choice-design.md`.
- Replacing the dev and CI Keycloak with a mock OIDC server, tracked in plan 4.
