# Plan 2: local mode ("On this device")

Spec: `docs/superpowers/specs/2026-12-03-frontend-local-and-self-hosted-design.md`, sections 3 to 7 and 9.
Repo: `pestana1213/wealth-frontend` (`../wealth-frontend-public`).
Status: merged by 2026-12-05.

A second `WealthStore`, `LocalStore`, keeps all data in SQLite on the device under the service's
rules. A first-launch picker chooses "On this device" or "On my server"; Settings can switch. Local
data exports to a file and imports back.

## Found in the prototype, 2026-12-03

- `@capacitor-community/sqlite@8.1.1` supports Capacitor 8. On the web it runs through `jeep-sqlite`,
  sql.js in WebAssembly saved to IndexedDB; a row survived a reload in Chromium.
- The CSP needs `'wasm-unsafe-eval'` in `script-src`, or the compile is refused.
- The wasm must be served at `/assets/sql-wasm.wasm` and come from the sql.js version jeep-sqlite
  bundles, 1.11.0. The npm sql.js 1.17.0 fails with `LinkError: Import #34`.
- Node 22.13+ ships `node:sqlite`, so unit tests need no native dependency.
- The service image on GHCR is private, so the parity CI job builds wealth-service from source.
- The local realm's `wealth-dev` client allows direct grants, so the parity runner gets tokens
  without a browser, and admin `admin` / `admin` creates a fresh user per scenario.

## Decisions

| Decision | Reason |
| --- | --- |
| `Db` port in `lib/local/db.ts`: `query`, `run`, `transaction`; adapters `node:sqlite` and `@capacitor-community/sqlite` | Nothing else imports a SQLite library. |
| `Cents` branded number, parsed once from the decimal strings | Rules never see strings. |
| Rules are pure functions in `lib/local/rules/` returning rows to write or `{ status, key }` | `LocalStore` is a shell: one transaction per method, load, call a rule, write, throw. |
| `LocalStore` takes `today: () => string` | Tests fix the date. |
| `Mode = { kind: 'local' } \| { kind: 'server'; url }` in `wealth:mode`; `currentStore()` picks the store | An existing install with a saved server becomes `server` without seeing the picker. |
| Scenario `{ name, steps, dashboard? }`; dates as offsets from today, ids as named references | Final dashboards compare field by field with ids replaced by names. |
| PR0 to PR2 branch from `main`; the rest stack in order | Each PR reviews alone and merges in order. |

## PRs

All merged. Each had unit, live and perf checks in its description.

| PR | Change |
| --- | --- |
| PR0 | Language follows the device at first launch: `pt` when `navigator.language` starts with `pt`, else `en`; a stored choice wins. |
| PR1 | Scenario format and runner, passing against the real service; `npm run test:parity` and a CI job. One scenario per rule in spec section 5, refusals included. |
| PR2 | `Db` port, `node:sqlite` adapter, schema v1, idempotent migrations, UUIDv7 ids. |
| PR3 | `LocalStore` without recurring. A property test checks cached balances equal balances rebuilt from history. `dashboard()` and `transactions(0)` with 5 000 movements must stay under 50 ms. |
| PR4 | `LocalStore` recurring, including month-end clamping and an idempotent `catchUpAuto(today)`. |
| PR5 | SQLite on Android and the web: wasm copied from jeep-sqlite's bundled version, `'wasm-unsafe-eval'`, precached wasm, one writer per browser. Main JS chunk may grow at most 50 kB gzip. |
| PR6 | Mode picker before the intro, Settings switch, `currentStore()` by mode. Review-gated. |
| PR7 | Export, import, persistent storage, backup reminder. Export and import of 5 000 movements under 2 s. Review-gated. |

## Unproven

- Sync; the schema only keeps it possible.
- AUTO parity, if the server job cannot be triggered from a test.
- Web data loss when the browser evicts storage despite `persist()`. Export and the reminder
  mitigate it.
- iOS.
