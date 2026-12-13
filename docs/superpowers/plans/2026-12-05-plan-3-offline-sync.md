# Plan 3: offline sync for server mode

Spec: `docs/superpowers/specs/2026-12-05-offline-sync-design.md`. Builds on plan 2: `LocalStore`,
the `Db` port, the parity scenarios and the `Mode` model.

## PRs and status

S is `pestana1213/wealth-service`, F is `pestana1213/wealth-frontend`.

The owner delegated the F3 and F5 reviews on 2026-12-13. Every decision taken without the owner is
in `wealth-frontend/docs/offline-sync-decisions.md`. Open server item: `pendingReason` in the
snapshot's `RecurringItem`.

| PR | Repo | Change | Depends on | Review-gated | Status |
| --- | --- | --- | --- | --- | --- |
| S1 | S | Creates accept a client id; a repeat returns the existing record | none | no | done, wealth-service#7, 2026-12-10 |
| S2 | S | Reversal, confirm, skip and reschedule take an explicit date or occurrence | none | no | done, wealth-service#8, 2026-12-12 |
| S3 | S | PATCH takes the expected version; 409 with the current record | none | no | done, wealth-service#9, 2026-12-12 |
| S4 | S | `GET /v1/snapshot`, `X-Device-Id` kept on created rows | none | no | done, wealth-service#5, 2026-12-05 |
| S5 | S | The AUTO recording job | S2 | no | done, wealth-service#10, 2026-12-12 |
| F1 | F | Device copy from the snapshot; offline is read-only with a banner | S4 | yes | done, wealth-frontend#11, 2026-12-06 |
| F2 | F | The outbox | F1, S1, S2, S3 | no | done, wealth-frontend#12, 2026-12-13 |
| F3 | F | "Couldn't sync" list and connection indicator | F2 | yes | done, wealth-frontend#15, 2026-12-13, merged by delegation |
| F4 | F | Pull every minute and on foreground; device name in history | F2, S4 | no | done, wealth-frontend#14, 2026-12-13 |
| F5 | F | Move "On this device" data into an empty server account | F2, S1, S2 | yes | done, wealth-frontend#16, 2026-12-13, merged by delegation |

The repository owner builds S1 to S5 by hand; Claude builds F1 to F4. HTTP contract tests in
`wealth-frontend/test/contract/`, one file per server PR from `s1-client-ids.ts` to
`s5-auto-job.ts`, pin the server contract. An item is done when its file passes:

```bash
# wealth-service: docker compose up -d, then run the branch
RECURRING_AUTO_CRON='*/5 * * * * *' ./mvnw spring-boot:run
# wealth-frontend, main
WEALTH_SERVICE_URL=http://localhost:8080 KEYCLOAK_URL=http://localhost:8180 npm run test:contract
```

Every new field and header is optional; without them the service answers as before, and the "as
today" contract tests check it. Each server PR adds parity scenarios for what it changes, passing
against both the server and `LocalStore`.

## Server decisions

S1, client ids:
- POST `/accounts`, `/buckets`, `/goals`, `/transactions`, `/v1/recurring`,
  `/accounts/{id}/valuations` take an optional `id`. New: 201. Same user and content: 200 with the
  record. Other content: 409. Another user's id: 404, so ids reveal nothing.
- A repeated valuation with the same id and content answers 200, not the one-per-date 409.
- Trap: with a preset id, `save()` merges unless `@Version` is null. `Transaction` and
  `AccountValuation` have no `@Version`, so they need `Persistable<UUID>` or an explicit persist.

S2, explicit dates; `ExplicitDatesTests` (19), contract 12/12:
- `occurredAt` on reversal, `occurrenceOn` on confirm and skip, `asOf` on PATCH `/v1/recurring/{id}`.
  Missing means today.
- A repeated confirm or skip answers 200 with the first result; the first skip stays 204. A repeated
  confirm answers the first transaction even if it named another amount; the app shows the difference.
- 400: `occurrenceOn` not on the schedule or not due; `occurredAt` or `asOf` in the future.
- 409: confirming a skipped occurrence or skipping a confirmed one; naming one later than the oldest
  pending, since occurrences go in order; naming one before `nextOn` that a reschedule dropped.

S3, optimistic updates; `VersionedEditsTests` (23), contract 13/13:
- PATCH accounts, buckets, goals and recurring take an optional `version`. A mismatch answers 409
  with the current record at the top level, not problem+json, through `StaleVersionException`.
- Create responses, `RecurringResponse` and the dashboard views carry `version`.
- Metrics: `wealth_stale_edits_total{record}`; a stale recurring update counts as
  `wealth_recurring_total{result="stale"}`. Dashboard in golias-homelab.
- Not covered: two edits racing with the same version. The second fails on `@Version` at flush and
  answers the usual 409 problem+json.

S4, snapshot and device id; `SnapshotTests`, `SnapshotResponseTests`, `MovementDeviceTests`, contract 5/5:
- `GET /v1/snapshot`: accounts, buckets including archived, goals, transactions, valuations,
  recurring and skips, `version` on the four versioned records, amounts as text, seven queries in
  one `REPEATABLE_READ` transaction.
- `X-Device-Id` (migration 017) is kept on movements from create, reversal and confirm, returned by
  the snapshot and `GET /transactions`, and allowed by CORS.
- Metrics `wealth_snapshot_duration_seconds` and `wealth_snapshot_rows`; panels in golias-homelab#1.
- 5 000 movements on a laptop: server max 90 ms, client median 41 ms over 10 runs, 2.1 MB JSON
  (425 B per movement), 163 KB gzipped.

S5, the AUTO job; `AutoOccurrencesTests`, contract 3/3:
- Hourly and at startup, in parallel by owner. Settings in the README.
- A refused occurrence stays pending, listed in `/v1/recurring/due` with `reason`, retried up to 3
  times a day. Job movements carry no device id.

## Open server items

What is still open is in plan 5, `2026-12-13-plan-5-offline-sync-follow-ups.md`.


- [ ] Reversal has no client `id`, so a resent reversal is not safe like other creates; the app
      treats "already reversed" (409) as done. F5 needs it. Not in the contract tests.
- [x] The service does not compress responses (`server.compression.*` unset). With F4 pulling every
      minute per device, 2.1 MB against 163 KB matters on mobile data.

## Frontend items

F1, done: one database per server address; the snapshot replaces the copy in one transaction with
adjustment rows for unexplained balances; screens read `LocalStore` in both modes; offline shows an
"Offline, read only" banner. Import of 5 000 movements must stay under 1 s.

F2, the outbox:
- [x] Every change goes through `LocalStore` and the outbox in one transaction. A sender sends
      oldest first with device ids, explicit dates, expected versions and `X-Device-Id`. An entry
      leaves on success or "already done". Pull after each round. Offline changes allowed again.
- [x] Unit: a crash after send and before removal resends and converges; order holds.
- [x] Live: with the server off, record a movement, edit a bucket, confirm an occurrence; start the
      server; each arrives once on its original date; a second device sees it after its next pull.

F3, "Couldn't sync", review-gated:
- [x] Refused entries move to the list with the reason, dependants follow, redo opens the filled
      form, discard removes. The indicator shows offline, syncing, waiting and refused counts.
- [x] Live: two offline devices spend the same bucket; the second sees one entry and redoes it
      with a smaller amount.

F4, staying current:
- [x] Pull every minute while visible and on return to the foreground. History shows the recording device.
- [x] Live: a change on one online device shows on the other within a minute.

F5, move device data, review-gated:
- [x] Sign in, preview, replay local history through the outbox with device ids in dependency
      order, accounts at the sum of their adjustments; refuse a server account with data; switch
      to server mode when done.
- [x] Unit: replay order; an interrupted move resumed sends nothing twice.
- [x] Live: months of local data with recurrings, a skip and a reversal move to an empty account;
      the server's dashboard and history equal the device's; a second device sees the same.
- [x] Perf: time a move of 5 000 movements.

## Unproven

- More than two devices editing one record at once.
- Snapshot size past tens of thousands of movements.
- iOS.
