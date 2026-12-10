# Wealth frontend: local mode, self-hosted mode, open source

Date: 2026-12-03
Status: approved and built (plans 1 and 2 merged by 2026-12-05). Sign-in
without an OIDC provider: `2026-12-05-sign-in-choice-design.md`. Sync with a
server: `2026-12-05-offline-sync-design.md`.

## Intent

wealth-service is ready to be public. Its frontend (`../wealth-frontend`, a private
repo) is not. This design makes the frontend
publishable and lets it run in two modes:

- **Local**: all data lives on the device. For people who use the app for real
  and never run a server. The data is the product: it must last, it must be
  backed up and exported, and its shape must allow syncing with a server later.
- **Self-hosted**: the app talks to the person's own wealth-service, as today.

Sync between the two is a later project. This one must not make it harder.

## Goals

1. A public frontend repo with no personal infrastructure in it.
2. One static, installable build (PWA) that runs in the browser and is packaged
   for Android by Capacitor. No server of its own.
3. A first-launch choice between local and self-hosted, changeable in settings.
4. Local mode follows the same rules as wealth-service. Any operation the server
   would refuse, local mode refuses for the same reason. Shared test scenarios
   check this.
5. Local data that lasts: SQLite on Android and in the browser, persistent
   storage requested on the web, and an export/import file the person controls.
6. A data shape ready for sync: ids made on the device, history that is only
   added to, soft deletes, and balances that can be rebuilt from history.
7. English UI by default, Portuguese kept as a translation, strings in catalogs
   so others can add languages.

## Non-goals

- Sync, and anything that moves data between local mode and a server
  (including importing an export into a server).
- Export from self-hosted mode. The server's database backups cover it.
- iOS, multiple currencies (the service is EUR only), several profiles on one
  device.
- Automatic backups to a cloud or a folder. Reminders only (see Backups).
- Push notifications. They stay off as today (`NEXT_PUBLIC_PUSH_ENABLED`).
  Local reminders stay.

## Anti-goals (failure even if it works)

- Local mode that can lose data without the person having been warned and
  offered an export.
- Local and server rules that disagree, so that history recorded locally is
  history the server would have refused. Sync would then have no consistent
  answer.
- A public repo containing hostnames, client ids, GitOps steps or anything else
  from the author's homelab.
- Screens that need to know which mode they are in, other than the mode picker,
  settings and backup screens.

## Current state (what exists)

- Frontend: React 19 + TypeScript on vinext (Next-style app router on Vite,
  beta), Tailwind, shadcn components, Capacitor 8 for Android. About 9k lines.
  Portuguese only, strings written in the components.
- All data access goes through `request()` in `lib/api.ts`. Its only caller is
  `lib/use-wealth.ts`, which makes 23 distinct calls (see the list under
  WealthStore).
- Web build: server routes under `app/api/` do the Zitadel login with a client
  secret, keep the session in an encrypted cookie, and proxy `/api/wealth/*` to
  the service.
- Android build (`MOBILE_BUILD=1`): a static export. It calls the service
  directly with `CapacitorHttp` and logs in with PKCE in `lib/native-auth.ts`
  (oauth4webapi, custom URL scheme callback).
- Tied to the author's setup: Zitadel and API hostnames on a tailnet
  (`.env.example`), `@openai/sites-vite-plugin` and `.openai/hosting.json`,
  `@cloudflare/vite-plugin` and wrangler, and a CI job that pushes an image tag
  to the private `golias-homelab` repo. No secrets were ever committed (checked
  `git log --all` for `.env*`, keystores, `google-services.json`).
- Service: no CORS configuration. Only health, metrics and API docs are public.

## Approaches considered

### How local mode plugs into the screens

- **A. A pretend server in the app.** Answer the same 23 HTTP calls from SQLite
  behind `request()`. The fewest changes, but local mode becomes routing on URL
  strings, mistakes only show at runtime, and sync would have to fit around it.
- **B. A typed `WealthStore` interface with two implementations.** Chosen.
  `use-wealth.ts` calls methods, not URLs. `HttpStore` wraps today's
  `request()`. `LocalStore` runs the rules on SQLite. The change stays in one
  file, and sync later sits behind the same interface.
- **C. Always local, with the server as a sync target.** One mode instead of
  two, but it means building sync and new server endpoints now. Rejected:
  sync comes later.

### How the web build reaches a self-hosted server

- **A. Keep the web build's own server** (login cookie plus proxy). Rejected:
  the web app could no longer be a static PWA, and self-hosters would run two
  servers.
- **B. One static PWA everywhere, logging in from the browser with PKCE.**
  Chosen. It generalises `native-auth.ts` to the web and adds
  `CORS_ALLOWED_ORIGINS` to the service. The trade-off: the token is in
  browser storage, not a server-only cookie, so an injected script could read
  it. A strict Content-Security-Policy reduces that risk.

## Design

### 1. Repository

A new public repo, `wealth-frontend-public`, with fresh history, published the
same way as wealth-service-public. The private repo is left as it is.

Removed: `app/api/**`, `.openai/`, `@openai/sites-vite-plugin`,
`@cloudflare/vite-plugin`, wrangler and `.wrangler/`, `dist/`, `.idea/`,
`tsconfig.tsbuildinfo`, the GitOps step in CI, every tailnet hostname, and
"Zitadel" wherever it means "the identity provider" (`ZITADEL_*` becomes
`OIDC_*`). Added: MIT LICENSE, README in English (Portuguese version optional),
CONTRIBUTING, SECURITY, and a CI workflow running lint, typecheck, unit tests
and the parity tests.

The Android application id `com.joaonogueira.wealth`, which is also the login
callback scheme, stays. It is the author's own id, not infrastructure.

### 2. One static build

The static export that `MOBILE_BUILD=1` already produces becomes the only
build. It is served as a PWA (web manifest, service worker caching the app
shell, so the app opens offline in local mode) and packaged by Capacitor for
Android. The Dockerfile serves the files with nginx and sets the
Content-Security-Policy: `script-src 'self'`, and `connect-src 'self'` plus
the configured server and identity provider.

### 3. Modes and first launch

The first launch, before the existing four-step intro, asks:

```
  How do you want to keep your data?

  [ On this device ]       Nothing leaves this device.
                           Back it up with Export.

  [ On my server ]         Connect to your wealth-service.
                           Server URL: [____________]
```

The choice is saved on the device (`wealth:mode`). Settings can switch it.
Switching never deletes local data: going back to local finds it untouched.

For self-hosted, the person types only the server URL. The service gets a new
public endpoint, `GET /client-config`, that returns the issuer and the public
client id (from new settings `OIDC_PUBLIC_CLIENT_ID`, plus the existing
`OIDC_ISSUER_URI`). The app reads that and runs PKCE against the issuer.

### 4. WealthStore

`lib/store.ts` defines the interface. `use-wealth.ts` gets a store from the
current mode and calls only that. One method per current call:

| Today's call | Method |
|---|---|
| `POST /users/me` | `register()` (local: creates the device's single user once) |
| `GET /dashboard` | `dashboard()` |
| `GET /transactions?page=N` | `transactions(page)` (10 per page, newest first) |
| `POST /transactions` | `createTransaction(input)` |
| `POST /transactions/{id}/reversal` | `reverseTransaction(id)` |
| `POST /accounts`, `PATCH /accounts/{id}` | `createAccount`, `updateAccount` |
| `GET/POST /accounts/{id}/valuations` | `valuations(accountId, from?)`, `createValuation` |
| `POST/PATCH/DELETE /buckets/{id}` | `createBucket`, `updateBucket`, `archiveBucket` |
| `POST/PATCH/DELETE /goals/{id}` | `createGoal`, `updateGoal`, `deleteGoal` |
| `GET/POST/PATCH/DELETE /v1/recurring` | `recurring()`, `createRecurring`, `updateRecurring`, `deleteRecurring` |
| `GET /v1/recurring/due` | `dueOccurrences()` |
| `POST /v1/recurring/{id}/confirm`, `/skip` | `confirmOccurrence(id, body)`, `skipOccurrence(id)` |

Inputs and outputs keep the shapes in `lib/types.ts`. Amounts go in as decimal
strings and come out as numbers, as today.

Errors: both stores throw the existing `ApiError` with the same `status`
(400, 404, 409) and an RFC 9457-shaped problem, so the screens' error handling
and `withRetry` stay as they are. Messages from `LocalStore` are translation
keys, rendered in the current language. The server's own `detail` text is
shown as it comes.

### 5. Local store and its rules

**Engine.** `@capacitor-community/sqlite` on Android (native SQLite) and on the
web (its `jeep-sqlite` web component, SQLite in WebAssembly saved to
IndexedDB). One API, one schema, one set of queries.

**One writer at a time.** Every store method is one SQLite transaction. On the
web, a Web Lock (`navigator.locks`) lets only one tab write. Other tabs show
"open in another tab" and reload their data when told through a
BroadcastChannel.

**Schema.** It mirrors the service's tables (accounts, buckets, goals,
transactions, account_valuations, recurring, recurring_skips), with a local
`schema_version` and migrations run on open. Additions for sync:

- ids are UUIDv7, made on the device (sortable, unique across devices);
- every row has `created_at`, `updated_at` and `deleted_at` (a soft delete).
  Goals and recurrings, which the server deletes outright, are soft-deleted
  here;
- `meta` holds `device_id` (made on first launch) and the format version;
- money is stored as integer cents. The service uses `NUMERIC(19,2)`, so
  cents are exact, and JS integers are exact far past any personal balance;
- **balances can be rebuilt from history.** The service sets a balance
  directly in three places: an account's opening amount, a bucket's opening
  amount, and `PATCH /buckets/{id}` with `currentAmount`. Locally each of these
  is also written as a row in `balance_adjustments` (target, amount set, the
  previous amount, when). The cached `current_amount` must always equal the
  adjustments plus the transactions, and tests check that. Sync can then
  exchange history instead of balances.

**Rules to port, from the service code** (read the Java for detail):

- *Ledger* (`transaction/actions/Ledger.java`, `CreateTransactionAction`): a
  movement needs an origin or a destination, and they must differ. Each side
  is an account or a bucket, never both; a bucket side resolves to its
  account. The type comes from the sides: no origin is income, no destination
  is an expense, both is a transfer. Accounts may go negative. A bucket may
  not (400). Both sides in the same account only move bucket balances; both
  in the same bucket do nothing.
- *Reversal* (`ReverseTransactionAction`): records the mirror movement, dated
  today, with the description "Reversal of {id}" and `reversalOf` set. A
  reversal cannot be reversed; a transaction can be reversed once (409). It is
  refused when a bucket involved was archived or moved since (409).
- *Buckets*: the opening amount defaults to 0. Archiving needs a zero balance
  and does nothing the second time. Moving to another account needs a zero
  balance. Editing an archived bucket is refused, and so is a goal on an
  archived bucket (409).
- *Valuations*: only for `INVESTMENT` accounts; one per account per date
  (409). `invested` = the balance minus the net inflow after `valuedAt`.
- *Dashboard* (`GetDashboardAction`): only active buckets. Per account,
  allocated = the sum of its buckets and available = balance − allocated. An
  account's market value = the valuation + (balance − invested), or the
  balance when there is no valuation. Gain = the sum of (value − invested)
  over valued accounts. Accounts are ordered by name, buckets by name, goals
  nearest deadline first.
- *Recurring* (`recurring/entity/Recurring.java` and its actions): weekly
  (1 = Monday), monthly or yearly. The day is clamped to the month's last day,
  and yearly takes its month from `startsOn`. `nextOn` is the first occurrence
  not yet handled, null after `endsOn`. Confirm and skip always take the
  oldest occurrence that is due. Confirm posts through the ledger, linked to
  (recurring, date). A schedule change recomputes from max(today, nextOn) and
  drops occurrences pending before today. **AUTO**: the service has a daily
  job; locally, AUTO occurrences due up to today are recorded when the app
  opens and when it comes back to the foreground.

### 6. Parity tests (keeping the two sets of rules the same)

`test/scenarios/*.json`: each scenario is a list of store calls, with the
expected result or error status after each one, and an expected dashboard at
the end. Dates are fixed by a clock the test controls. They run in two ways:

- against `LocalStore` (with an in-memory SQLite), as unit tests in CI;
- against `HttpStore` and a real wealth-service started with
  `docker compose` from the service repo, in a separate CI job and with
  `npm run test:parity` locally.

Every rule in section 5 has at least one scenario, including the refusals.
When the service's rules change, the scenario changes first, and both sides
must pass.

### 7. Lasting data, backups, export

- **Web**: ask `navigator.storage.persist()` when local mode is chosen, and
  offer to install the app. If storage is not persistent, Settings says so,
  explains that the browser may delete the data, and points to Export.
- **Export**: one JSON file, `wealth-backup-YYYY-MM-DD.json`:
  `{ "format": "wealth-backup", "version": 1, "exportedAt", "deviceId",
  "data": { every table, including archived and soft-deleted rows } }`.
  Android saves it through the share sheet; the web downloads it.
- **Import** (local mode only): checks the format and version, shows what it
  contains (number of accounts, movements, date range), and after
  confirmation **replaces** the local data in one transaction. Merging is
  sync's job, not import's.
- **Reminders**: Settings shows the last export date. After 30 days without an
  export, and once there is data, the home screen shows a dismissible nudge to
  back up.

### 8. Self-hosted mode

- The service gets `CORS_ALLOWED_ORIGINS` (comma-separated, empty by default =
  CORS off) and `GET /client-config` (public). README and compose are updated.
- The frontend's login is one PKCE flow for both platforms, built from
  `native-auth.ts`. The redirect is the app's own `/callback` page on the web
  and the custom scheme on Android. Tokens and the refresh token are kept in
  storage (Capacitor Preferences on Android, localStorage on the web).
- `POST /users/me` runs after login, as the server-side callback does today.
- OIDC is not the only way in: a server may instead be protected by one
  server password (`WEALTH_ACCESS_TOKEN`), and `/client-config` says which.
  See `2026-12-05-sign-in-choice-design.md`.
- The public client's access tokens must carry the audience the service
  checks (`OIDC_AUDIENCE`) and the `openid` scope. The README's identity
  provider section says how to set up that public client, with Keycloak in
  `compose.yaml` as the worked example (its realm gets a `wealth-web` public
  client with the frontend's dev origin as a redirect URI).
- The parity job pulls the service image that wealth-service-public's CI
  already publishes, instead of building it.

### 9. Languages

A typed catalog per language (`lib/i18n/en.ts`, `lib/i18n/pt.ts`), with
`en.ts` the source of the keys so a missing key fails typecheck. A `t(key,
params)` function, without an i18n library. The language comes from
`navigator.language`, falling back to English, and can be overridden in
Settings. Numbers and dates already go through `Intl`; their locale follows
the chosen language, and the currency stays EUR. Category labels, `ApiError`
fallback messages and field names move into the catalogs.

## Left to the builder

- Whether to stay on vinext (beta) or move to a plain Vite + React SPA, now
  that the server routes are gone. Moving is fine if the static export is
  awkward.
- Exact method signatures of `WealthStore`, the migration runner, and the
  service worker tooling.
- How the scenario runner resets the service between scenarios (a fresh user
  per scenario is enough).
- The order of the work. A suggestion: public repo and cleanup, the
  WealthStore refactor with HttpStore, browser PKCE and the service changes,
  then i18n, then LocalStore with the parity tests, then backups and the mode
  picker.
