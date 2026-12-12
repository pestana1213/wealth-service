# Plan 3: offline sync for server mode

Spec: `docs/superpowers/specs/2026-12-05-offline-sync-design.md`.
Starts after plan 2 (local mode) has landed: it builds on `LocalStore`, the
`Db` port, the parity scenarios and the `Mode` model.

## What changes

Server mode keeps a copy of the data on the device and always reads it, so
the app works with the server off. Every change goes through an outbox that is
sent when the server is reachable; refusals land in a "Couldn't sync" list.
The server learns to accept client ids, explicit dates, expected versions and
a device id, publishes a snapshot, and finally records AUTO recurrings.

## PRs in landing order

Repos: **S** = `pestana1213/wealth-service`, **F** = `pestana1213/wealth-frontend`.

| PR | Repo | Change | Depends on | Review-gated |
|---|---|---|---|---|
| S1 | S | Creates accept a client id; repeating a create returns the existing record | none | no |
| S2 | S | Reversal, confirm, skip and reschedule take an explicit date or occurrence; confirm/skip twice answers "already done" | none | no |
| S3 | S | PATCH takes the expected version, 409 with the current record on mismatch | none | no |
| S4 | S | `GET /v1/snapshot` and `X-Device-Id` kept on created rows | none | no |
| S5 | S | The AUTO recording job | S2 | no |
| F1 | F | Server mode keeps a device copy from the snapshot and reads from it; offline is read-only with a banner (level 1) | S4 | **yes** |
| F2 | F | The outbox: every change applied on the device, queued, sent; idempotent resend | F1, S1, S2, S3 | no |
| F3 | F | "Couldn't sync" list with redo and discard; connection indicator | F2 | **yes** |
| F4 | F | Pull every minute while open and on foreground; device name in history | F2, S4 | no |
| F5 | F | Move "On this device" data into an empty server account | F2, S1, S2 | **yes** |

**Owners.** S1–S5 are built by the repository owner by hand. F1–F4 are
built by Claude. The server contract is pinned by HTTP contract tests in
`wealth-frontend/test/contract/` (run with `npm run test:contract` against a
running service). They fail on today's server and must all pass before F2
starts. F1 needs only S4's part of them.

S1–S4 are independent and can run in parallel. Every server PR keeps today's
API working for a client that sends none of the new fields: the current app,
already deployed, must not notice. F1 is useful on its own (read-only when
the server is off) and can ship before F2.

Parity: the scenario format gains the new fields (client ids, explicit dates,
expected versions). Each server PR adds scenarios for what it changes and they
must pass against both the server and `LocalStore`.

---

## Status

| Item | State |
|---|---|
| S1 | **done**: wealth-service#7, merged 2026-12-10 |
| S2 | **done**: wealth-service#8, merged 2026-12-12 |
| S3 | **done** on `feat/s3-versions`, not merged yet |
| S4 | **done**: wealth-service#5, merged 2026-12-05 |
| S5 | to do (owner), after S2 |
| F1 | **done**: wealth-frontend#11, merged 2026-12-06 |
| F2 | can start once S3 is merged |

Each item is done when its file in `wealth-frontend/test/contract/`
(`s1-client-ids.ts` … `s5-auto-job.ts`) passes:

```bash
# wealth-service: docker compose up -d, then run your branch
RECURRING_AUTO_CRON='*/5 * * * * *' ./mvnw spring-boot:run
# wealth-frontend (main)
WEALTH_SERVICE_URL=http://localhost:8080 KEYCLOAK_URL=http://localhost:8180 npm run test:contract
```

Rules for every item: each new field and header is optional, and without
them the service answers exactly as today (the "as today" contract tests check
it). Paths below are under `src/main/java/com/finance/wealth_service/`.

## S1: creates accept a client id

- [ ] Depends on: nothing.
- [ ] Contract: POST `/accounts`, `/buckets`, `/goals`, `/transactions`,
      `/v1/recurring`, `/accounts/{id}/valuations` take an optional `"id"`
      (UUID). First create with an id: 201, under that id. Same id again,
      same user, same content: **200** with the existing record (a safe
      resend). Same id, different content: **409**. Id of another user's
      record: **404** (never reveal it exists). No id: as today.
- [ ] Request DTOs: add `UUID id` to `CreateAccountRequest`,
      `CreateBucketRequest`, `CreateGoalRequest`, `CreateTransactionRequest`,
      `CreateRecurringRequest`, `CreateValuationRequest`.
- [ ] Entities `Account`, `Bucket`, `Goal`, `Transaction`, `Recurring`,
      `AccountValuation`: drop `@GeneratedValue`; the constructor sets
      `id = requested != null ? requested : UUID.randomUUID()`.
      **Trap:** with the id preset, `save()` treats an entity as existing
      unless its `@Version` is null. `Transaction` and `AccountValuation` have
      no `@Version`, so `save()` would merge instead of insert: implement
      `Persistable<UUID>` with an `isNew` flag on them, or `persist` through
      the `EntityManager`.
- [ ] Each create action starts with one shared check: id given and found →
      same user and same content: return it (200); same user, other content:
      409; other user: 404.
- [ ] Controllers: `@ResponseStatus(CREATED)` → `ResponseEntity`, 201 for new,
      200 for a repeat.
- [ ] Undecided: a reversal is a create too (POST `/transactions/{id}/reversal`).
      Taking an optional `id` for the movement it creates would make resending
      it safe like every other create; without it the app treats "already
      reversed" (409) as done. Not in the contract tests yet.
- [ ] Note: a repeated valuation for the same date answers 409 today (one per
      date); with the same id and content it must answer 200.

## S2: explicit dates for replayed actions: done (wealth-service#8)

- [x] Depends on: nothing.
- [x] Contract, replacing each `LocalDate.now()`; missing field = today:

      | Endpoint | Optional field | Today's code |
      |---|---|---|
      | POST `/transactions/{id}/reversal` | `occurredAt` (new small body) | `transaction/actions/ReverseTransactionAction.java` |
      | POST `/v1/recurring/{id}/confirm` | `occurrenceOn` (`ConfirmOccurrenceRequest`) | `recurring/actions/ConfirmOccurrenceAction.java` |
      | POST `/v1/recurring/{id}/skip` | `occurrenceOn` (new small body) | `recurring/actions/SkipOccurrenceAction.java` |
      | PATCH `/v1/recurring/{id}` | `asOf` (`UpdateRecurringRequest`) | `recurring/actions/UpdateRecurringAction.java` |

- [x] Confirm or skip of an occurrence already confirmed/skipped: **200** with
      the existing result (the first skip stays 204). Today a second confirm
      records the *next* occurrence: that must stop when `occurrenceOn` is given.
- [x] `occurrenceOn` not on the schedule, or not due yet: **400**. So are
      `occurredAt` and `asOf` in the future.
- [x] Decided: confirming an occurrence that was skipped, or skipping one that
      was confirmed: **409**. Naming an occurrence later than the oldest pending
      one: **409** (occurrences are handled in order). One older than `nextOn`
      that was neither confirmed nor skipped (dropped by a reschedule): **409**.
- [x] A repeated confirm answers the first transaction even if this one named
      another amount; the app compares and shows the difference.
- [x] Tests: `ExplicitDatesTests` (19); contract S2 12/12.

## S3: optimistic updates: done (`feat/s3-versions`)

- [x] Depends on: nothing.
- [x] Contract: PATCH `/accounts/{id}`, `/buckets/{id}`, `/goals/{id}`,
      `/v1/recurring/{id}` take an optional `"version"`. Mismatch: **409** whose
      body is the current record itself (`id`, fields, `version` at the top
      level, not a problem+json). No version: as today.
- [x] Every response returning these records carries `version`:
      `CreateAccountResponse`, `CreateBucketResponse`, `CreateGoalResponse`,
      `RecurringResponse`, and the dashboard's `AccountView`, `BucketView`,
      `GoalView`. (`getVersion()` exists on the four entities since S4.)
- [x] `Update*Request`: add `Long version`. Update actions: on mismatch throw
      a new exception carrying the current record; `exception/GlobalExceptionHandler.java`
      maps it to 409 with that record as the body (`StaleVersionException.check`).
- [x] Metrics: `wealth_stale_edits_total{record}`, counted in the handler;
      a stale recurring update is `wealth_recurring_total{result="stale"}`, not
      `invalid`. Dashboard: golias-homelab.
- [x] Not covered: two edits racing with the same version. The second fails on
      `@Version` at flush and answers today's 409 problem+json, not the record.
- [x] Tests: `VersionedEditsTests` (23); contract S3 13/13.

## S4: snapshot and device id: done (wealth-service#5)

- [x] `GET /v1/snapshot` (`snapshot/`): accounts, buckets (archived too),
      goals, transactions, valuations, recurring, skips; `version` on the four
      versioned records; amounts as text; seven queries in one
      `REPEATABLE_READ` transaction.
- [x] `X-Device-Id`: migration 017, `common/DeviceId.java` +
      `config/DeviceIdResolver.java`, kept on movements (create, reversal,
      confirm), returned by the snapshot and `GET /transactions`; CORS allows it.
- [x] Metrics `wealth_snapshot_duration_seconds`, `wealth_snapshot_rows`;
      panels in golias-homelab#1.
- [x] Tests: `SnapshotTests`, `SnapshotResponseTests`, `MovementDeviceTests`;
      contract S4 5/5.
- [x] Perf, 5 000 movements on a laptop: server max 90 ms, client median
      41 ms (10 runs); 2.1 MB JSON (425 B per movement), 163 KB gzipped.
- [ ] Follow-up: the service does not compress responses
      (`server.compression.*` unset). With a pull every minute per open device
      (F4), 2.1 MB vs 163 KB matters on mobile data.

## S5: the AUTO job

- [ ] Depends on: S2.
- [ ] `@EnableScheduling` on `WealthServiceApplication`.
- [ ] `recurring/actions/RecordAutoOccurrencesAction.java` (empty today): for
      every AUTO recurring, record each due occurrence up to today, oldest
      first, through the same path as confirm. The unique
      (recurring, occurrence) key makes a second run harmless. A refused
      occurrence stays pending, with the rest of that schedule, for the next run.
- [ ] Schedule: `@Scheduled(cron = "${RECURRING_AUTO_CRON:0 0 3 * * *}")`
      plus one run on `ApplicationReadyEvent`. The contract tests need the cron
      shortened (`*/5 * * * * *`) while they wait.
- [ ] `ListDueOccurrencesAction` / `DueOccurrenceResponse`: a pending AUTO
      occurrence is listed with a `reason` (the ledger's message). CONFIRM
      occurrences are unchanged.
- [ ] Movements recorded by the job carry no device id.

## F1: device copy for server mode: done (wealth-frontend#11)

- [ ] Depends on: S4.
- [ ] Change: a server-mode database per server address. On open and after
      each successful call, pull the snapshot and replace the copy in one
      transaction, adding the balance adjustments the history does not
      explain. Screens read `LocalStore` in both modes. When the server is
      unreachable, show the copy with an "Offline, read only" banner and
      disable changes.
- [ ] Unit: snapshot import keeps the balance invariant; a failed import leaves the old copy.
- [ ] Live, web and Android: load with the server up, stop it, reload: same data, banner shown, no errors.
- [ ] Perf: snapshot import of 5 000 movements on the device; fail above 1 s.

## F2: the outbox

- [ ] Depends on: F1, S1, S2, S3.
- [ ] Change: every change goes through `LocalStore` and into the outbox
      (same transaction), then a sender sends entries oldest first with the
      device's ids, explicit dates and expected versions, and `X-Device-Id`.
      An entry leaves the outbox on success or "already done". After a send
      round, pull. Offline, changes are allowed again.
- [ ] Unit: crash after send but before removal resends and converges; order is kept.
- [ ] Live: with the server off, record a movement, edit a bucket, confirm an
      occurrence; start the server; everything arrives once, on the original
      dates; a second device sees it after its next pull.
- [ ] Perf: n/a.

## F3: "Couldn't sync" and the indicator (review-gated)

- [ ] Depends on: F2.
- [ ] Change: refused entries move to the list with reason; dependent entries
      follow; redo opens the filled-in form; discard removes. The indicator
      shows offline / syncing / waiting count / refused count.
- [ ] Live: two devices offline spend the same bucket; the second sees one entry in the list and can redo it with a smaller amount.
- [ ] Perf: n/a.

## F4: staying current across devices

- [ ] Depends on: F2, S4.
- [ ] Change: pull every minute while the app is visible and on return to
      the foreground. History shows the device that recorded a movement.
- [ ] Live: two devices online; a change on one shows on the other within a minute.
- [ ] Perf: n/a (one snapshot per minute; S4 measured it).

## F5: move device data to a server (review-gated)

- [ ] Depends on: F2, S1 (with ids on reversals), S2.
- [ ] Change: as the spec's "Moving from On this device to a server": sign
      in, preview, replay the local history through the outbox with the
      device's ids in dependency order, accounts opened at the sum of their
      adjustments; refuse a server account that already has data; switch to
      server mode when done.
- [ ] Unit: the replay order; an interrupted move resumed sends nothing twice.
- [ ] Live: a device with months of local data, recurrings, a skip and a
      reversal moves to an empty account; the server's dashboard and history
      equal the device's; a second device sees the same.
- [ ] Perf: moving 5 000 movements; record the time.

## What stays unproven

- Behaviour with many devices editing the same record at once beyond two.
- Snapshot size past tens of thousands of movements; deltas wait for a measurement.
- iOS.
