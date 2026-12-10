# Plan 2: local mode ("On this device")

Spec: `docs/superpowers/specs/2026-12-03-frontend-local-and-self-hosted-design.md`, sections 3–7 and 9.
Repo for every PR: `pestana1213/wealth-frontend` (`../wealth-frontend-public`), unless a PR says otherwise.

## What changes

The app gains a second `WealthStore`, `LocalStore`, that keeps every account,
bucket, goal, movement, valuation and recurring transaction in SQLite on the
device, following the same rules as wealth-service. A first-launch picker lets
a person choose "On this device" or "On my server", and Settings can switch.
Local data can be exported to a file and imported back. Screens do not change:
they already talk only to `WealthStore`.

## Settled before writing (prototype, 2026-12-03)

- `@capacitor-community/sqlite@8.1.1` supports Capacitor 8 (`peerDependencies: @capacitor/core >=8.0.0`).
- On the web it runs through `jeep-sqlite` (sql.js in WebAssembly, saved to IndexedDB).
  Measured in Chromium against a Vite dev server: it opens, writes, and the row
  count goes 1 → 2 across a reload.
  - The CSP must allow `'wasm-unsafe-eval'` in `script-src`. With today's
    `script-src 'self'` the compile is refused (seen: "violates the following
    Content Security policy directive").
  - The wasm file must be served at `/assets/sql-wasm.wasm` and must be the
    one from the sql.js version jeep-sqlite **bundles** (1.11.0), not the
    sql.js npm installs next to it (1.17.0 gives `LinkError: Import #34`).
- Node 22.13+ ships `node:sqlite` (SQLite 3.49.1), so unit tests need no native
  dependency.
- The service image on GHCR is private (anonymous pull: 403), so the parity CI
  job builds wealth-service from source unless the package is made public.
- The local Keycloak realm has user `dev`/`dev` and client `wealth-dev` with
  direct access grants, so the parity runner can get tokens without a browser.
  Admin `admin`/`admin` can create a fresh user per scenario.

## Data shapes (decided)

- **`Db` port** (`lib/local/db.ts`): `query<T>(sql, params)`, `run(sql, params)`,
  `transaction<T>(fn: (tx: Db) => Promise<T>)`. Adapters: `node:sqlite` for
  tests, `@capacitor-community/sqlite` for Android and web. Nothing else
  imports a SQLite library.
- **Money**: `type Cents = number & { readonly cents: unique symbol }`, parsed
  once from the decimal strings the store receives, formatted back to numbers
  on the way out. Rules never see strings.
- **Rules are pure functions** in `lib/local/rules/` (ledger, reversal,
  buckets, valuations, dashboard, recurring schedule). They take typed rows
  and return the rows to write, or a refusal `{ status: 400 | 404 | 409, key }`.
  `LocalStore` is the thin shell: one SQLite transaction per method, load
  rows, call a rule, write rows, throw `ApiError` for a refusal.
- **Clock**: `LocalStore` takes `today: () => string` (yyyy-mm-dd), so tests fix the date.
- **Mode**: `type Mode = { kind: 'local' } | { kind: 'server'; url: string }`,
  stored as `wealth:mode`. `currentStore()` picks the store from it.
- **Scenario** (`test/scenarios/*.json`): `{ name, steps: Step[], dashboard? }`.
  A step names a `WealthStore` method, its arguments (dates as offsets from
  today, ids as references to names captured earlier), and the expectation:
  success, or the error status. The final dashboard is compared field by
  field after both sides are normalized (ids replaced by names).

## PRs in landing order

| PR | Change | Depends on | Review-gated |
|---|---|---|---|
| PR0 | Language follows the phone or browser at first launch | none | no |
| PR1 | Scenario format and runner, proven against the real wealth-service | none | no |
| PR2 | `Db` port, `node:sqlite` adapter, schema v1, migrations | none | no |
| PR3 | `LocalStore` minus recurring: ledger, reversals, accounts, buckets, goals, valuations, dashboard, paging | PR1, PR2 | no |
| PR4 | `LocalStore` recurring: schedule, due, confirm, skip, edit, AUTO catch-up | PR3 | no |
| PR5 | SQLite on Android and the web: adapter, wasm asset, CSP, service worker, one writer per browser | PR2 | no |
| PR6 | Mode picker, Settings switch, `currentStore()` by mode | PR3, PR4, PR5 | **yes** (new first-launch interaction) |
| PR7 | Export, import, persistent storage, backup reminder | PR6 | **yes** (new Settings interaction) |

Branching: PR0, PR1 and PR2 branch from `main` and can run in parallel. The
rest stack in the order above: each branches from the one before and its PR
targets that branch, so it can be reviewed alone and merged in order.

Files each PR may touch:

- PR0: `lib/i18n/index.ts`, `test/i18n.test.ts`.
- PR1: `test/scenarios/**`, `test/parity/**`, `package.json` (scripts), `.github/workflows/ci.yaml` (new job), `README.md` (one paragraph).
- PR2: `lib/local/db.ts`, `lib/local/node-db.ts`, `lib/local/schema.ts`, `lib/local/migrate.ts`, `test/local/**`.
- PR3: `lib/local/rules/**`, `lib/local/store.ts`, `lib/local/money.ts`, `lib/i18n/{en,pt}.ts` (refusal messages), `test/local/**`, `test/scenarios/**` (only to add scenarios; an existing one changes only if the server disagrees with it).
- PR4: `lib/local/rules/recurring.ts`, `lib/local/store.ts`, `test/local/**`, `test/scenarios/**`.
- PR5: `lib/local/capacitor-db.ts`, `lib/local/writer-lock.ts`, `scripts/copy-sql-wasm.mjs`, `package.json`, `nginx/security-headers.conf.template`, `scripts/build-sw.mjs`, `test/**`, `android/` (Capacitor sync output only).
- PR6: `lib/store/index.ts`, `lib/mode.ts`, `lib/use-wealth.ts`, `app/page.tsx`, `components/welcome.tsx`, `components/flows.tsx` (Settings), `components/intro.tsx` if the picker sits before it, `lib/i18n/{en,pt}.ts`, `test/**`, `README.md`.
- PR7: `lib/local/backup.ts`, `components/flows.tsx` (Settings), `components/screens.tsx` (home nudge), `lib/i18n/{en,pt}.ts`, `test/**`.

---

## PR0: language follows the device at first launch

- [ ] Depends on: nothing.
- [ ] Change: with nothing stored under `wealth:language`, pick `pt` when
      `navigator.language` starts with `pt`, otherwise `en` (spec section 9).
      A stored choice always wins.
- [ ] Result: a Portuguese phone opens the app in Portuguese, an English or any
      other phone in English, and the switch still overrides it.
- [ ] Unit: tests for `pt-PT`, `pt-BR`, `en-US`, `fr-FR` and a stored override.
- [ ] Live: Chromium with `locale: 'pt-PT'` and then `'en-US'`, fresh storage,
      against `npm run dev`: the welcome screen reads "Entra na tua conta." and
      then "Sign in to your account.".
- [ ] Perf: n/a (one string comparison at load).

## PR1: scenarios and runner, proven against wealth-service

The scenarios are the specification LocalStore must meet. They land first and
pass against the real server, so later PRs have a fixed target.

- [ ] Depends on: nothing.
- [ ] Change:
  - `test/parity/run.ts` runs a scenario against any `WealthStore`.
  - `test/parity/http.test.ts` runs every scenario against `HttpStore` and a
    wealth-service started from `../wealth-service-public/compose.yaml` plus the
    service itself (`./mvnw spring-boot:run` or its Dockerfile). For each
    scenario it creates a fresh Keycloak user through the admin API and gets a
    token with the `wealth-dev` password grant.
  - `npm run test:parity` runs it; plain `npm test` skips it.
  - A CI job checks out `pestana1213/wealth-service`, builds and starts it with
    Postgres and Keycloak, and runs `test:parity`.
- [ ] Scenarios: at least one per rule in spec section 5, refusals included:
      income, expense, transfer, same-account bucket moves, same-bucket no-op,
      a bucket going negative (400), origin equal to destination (400),
      reversal once (then 409), reversing a reversal (409), reversal after a
      bucket was archived or moved (409), archive needs zero balance, a second
      archive is a no-op, moving a bucket needs zero balance, editing an
      archived bucket (409), a goal on an archived bucket (409), a valuation
      on a non-investment account (400 or what the server answers), two
      valuations on one date (409), `invested`, market value and gain on the
      dashboard, ordering of accounts, buckets and goals, paging of 10, and
      every recurring rule (weekly, monthly clamped to the month's end, yearly,
      `nextOn`, `endsOn`, confirm and skip oldest first, edit recompute, AUTO).
      AUTO occurrences come from the server's daily job, so its scenario
      expectation is written for what the server shows after the job runs; if
      the job cannot be triggered in a test, the scenario is marked local-only
      with the reason.
- [ ] Result: `npm run test:parity` passes against the real service.
- [ ] Unit: the runner's own reference and date-offset resolution.
- [ ] Live: the parity run itself is the live check. Paste its summary
      (scenarios, steps, passed).
- [ ] Perf: n/a.

## PR2: `Db` port, `node:sqlite` adapter, schema v1, migrations

- [ ] Depends on: nothing.
- [ ] Change: the `Db` port and its `node:sqlite` adapter. Schema v1 per spec
      section 5: accounts, buckets, goals, transactions, account_valuations,
      recurring, recurring_skips, balance_adjustments, meta (`device_id`,
      format version), `schema_version`. UUIDv7 ids made on the device.
      `created_at`, `updated_at`, `deleted_at` on every row. Money as integer
      cents. A migration runner that runs on open and is a no-op the second time.
- [ ] Result: opening an empty database creates schema v1 and a `device_id`.
      Opening it again changes nothing.
- [ ] Unit: migrations are idempotent; a failed migration rolls back; UUIDv7
      ids sort by creation time.
- [ ] Live: n/a. Nothing user-facing yet; PR5 drives the real engines.
- [ ] Perf: n/a.

## PR3: `LocalStore` without recurring

- [ ] Depends on: PR1, PR2 (merged or stacked).
- [ ] Change: pure rules in `lib/local/rules/` ported from the service code the
      spec names (`Ledger.java`, `CreateTransactionAction`,
      `ReverseTransactionAction`, the bucket and valuation actions,
      `GetDashboardAction`, `ListTransactions`). `LocalStore` implements every
      `WealthStore` method except the recurring ones (those throw until PR4).
      Each balance write also writes a `balance_adjustments` row, so a cached
      balance always equals its adjustments plus its transactions.
- [ ] Result: every non-recurring scenario passes against `LocalStore` on
      `node:sqlite` in `npm test`, with the same results the server gave in PR1.
- [ ] Unit: the scenarios, plus a property-style test that replays random
      valid movement sequences and checks every cached balance equals the
      balance rebuilt from history.
- [ ] Live: n/a until PR6 wires the store into the app.
- [ ] Perf: `dashboard()` and `transactions(0)` on `node:sqlite` with 5 000
      movements over 5 accounts and 20 buckets. Measure once and record the
      number; fail above 50 ms each.

## PR4: `LocalStore` recurring

- [ ] Depends on: PR3.
- [ ] Change: the schedule math from `recurring/entity/Recurring.java` as a
      pure module, plus `recurring`, `dueOccurrences`, `createRecurring`,
      `updateRecurring`, `deleteRecurring` (soft delete), `confirmOccurrence`,
      `skipOccurrence`. Confirm posts through the PR3 ledger. A
      `catchUpAuto(today)` records AUTO occurrences due up to today, and is
      idempotent: a second call records nothing.
- [ ] Result: every scenario passes against `LocalStore`, recurring included.
- [ ] Unit: the scenarios; month-end clamping (31st in February, leap years);
      `catchUpAuto` run twice records once.
- [ ] Live: n/a until PR6.
- [ ] Perf: n/a.

## PR5: SQLite on Android and the web

- [ ] Depends on: PR2.
- [ ] Change:
  - `capacitor-db.ts` implements `Db` over `@capacitor-community/sqlite`. On
    the web it registers `jeep-sqlite`, calls `initWebStore`, and saves to the
    store after each transaction.
  - `scripts/copy-sql-wasm.mjs` copies the wasm that matches the sql.js
    version jeep-sqlite bundles into `public/assets/sql-wasm.wasm`. It reads
    that version from jeep-sqlite itself rather than hardcoding it, and fails
    the build when it cannot.
  - The CSP gains `'wasm-unsafe-eval'` in `script-src`.
  - The service worker precaches the wasm.
  - A Web Lock lets one tab write. Other tabs show "open in another tab" and
    reload on a BroadcastChannel message.
- [ ] Result: the same `Db` works on Android (native SQLite) and in the browser.
- [ ] Unit: `copy-sql-wasm` picks the bundled version; the CSP template
      contains `'wasm-unsafe-eval'` (extend `test/require-csp.test.ts`).
- [ ] Live, web: build the Docker image, run it with nginx and the real CSP,
      and open a test page in Chromium (Playwright) that opens the database,
      writes, reloads and reads back. Pass when the count survives the reload
      and the console has no CSP or wasm errors.
- [ ] Live, Android: on the `Medium_Phone_API_36` emulator, the same
      write, force-stop, relaunch, read sequence. Pass when the row survives.
- [ ] Perf: web bundle and precache size before and after (the wasm is about
      0.6 MB). Record both; fail if the main JS chunk grows more than 50 kB
      gzip, since the wasm should be the only large addition.

## PR6: mode picker and Settings switch (review-gated)

- [ ] Depends on: PR3, PR4, PR5.
- [ ] Change: first launch asks "How do you want to keep your data?" with "On
      this device" and "On my server" (spec section 3), before the intro.
      `currentStore()` returns `LocalStore` or `HttpStore` from `wealth:mode`.
      Local mode skips login and `register()` creates the single local user
      once. `catchUpAuto` runs on open and on returning to the foreground.
      Settings shows the mode and can switch it. Switching never deletes local
      data. An existing install with a saved server or session becomes
      `{ kind: 'server' }` without seeing the picker.
- [ ] Result: a new person can use the whole app with no server.
- [ ] Unit: mode parsing and migration of existing installs; one render test
      that picks "On this device" and reaches the home screen.
- [ ] Live, web: in Chromium with fresh storage, pick "On this device", create
      an account, a bucket, an income, a transfer to the bucket and a monthly
      recurring, reload, and check the dashboard shows the same numbers.
      Switch to "On my server" and back, and check the data is still there.
- [ ] Live, Android: the same flow on the emulator, with a force-stop between.
- [ ] Live, existing install: seed a saved server and session (as in the
      earlier i18n check) and confirm no picker shows and the server data loads.
- [ ] Perf: n/a.
- [ ] Review: the operator tries the picker before merge.

## PR7: export, import, persistent storage, reminder (review-gated)

- [ ] Depends on: PR6.
- [ ] Change: spec section 7. Export writes `wealth-backup-YYYY-MM-DD.json`
      with every table, including archived and soft-deleted rows. On Android it
      goes through the share sheet; on the web it downloads. Import (local mode
      only) checks the format and version, shows counts and the date range,
      and after confirmation replaces the data in one transaction. On the web,
      `navigator.storage.persist()` is requested when local mode is chosen, and
      Settings explains when storage is not persistent. Settings shows the last
      export date. After 30 days without an export, and once there is data, the
      home screen shows a dismissible nudge.
- [ ] Result: a person can back up, wipe the app, import, and get the same
      dashboard.
- [ ] Unit: export then import round-trips byte-equal table contents; a wrong
      format or version is refused before anything changes; a failed import
      leaves the old data.
- [ ] Live, web: export, clear site data, choose local, import, and compare
      the dashboard text before and after.
- [ ] Live, Android: export through the share sheet to Files, uninstall,
      reinstall, import, and compare.
- [ ] Perf: export and import of 5 000 movements; record the time; fail above 2 s.
- [ ] Review: the operator tries export and import before merge.

## What stays unproven after this plan

- Sync. Out of scope by the spec; the schema only keeps it possible.
- AUTO parity, if the server's daily job cannot be triggered from a test (PR1
  says which).
- Data loss on the web when the browser evicts storage despite `persist()`.
  Export and the reminder are the mitigation, not a proof.
- iOS. Not targeted.
