# Plan 5: what offline sync still lacks

Plan 3 is merged: S1 to S5 and F1 to F5. This plan lists what it left open, from its open server
items, its "Unproven" list, the decision log in `wealth-frontend/docs/offline-sync-decisions.md`
and the device run on 2026-12-13. Plan 4, the server password, is separate and not started.

## PRs and status

S is `pestana1213/wealth-service`, F is `pestana1213/wealth-frontend`. As in plan 3, the owner
builds the S items, Claude builds the F items, and Claude writes a contract test for each S item
first, in `wealth-frontend/test/contract/`.

| PR | Repo | Change | Depends on | Status |
| --- | --- | --- | --- | --- |
| S6 | S | `pendingReason` in the snapshot's recurring items | none | |
| S7 | S | Reversal takes a client `id` | none | |
| S8 | S | Two edits racing with the same version answer the stale-version 409 | none | |
| S9 | S | Migration 020 adds 019's columns where they are missing | none | owner decides |
| S10 | S | `ETag` on `GET /v1/snapshot` | none | owner decides |
| S11 | S | A test that JSON responses are gzipped | none | |
| F6 | F | Drop the `/v1/recurring/due` request once S6 is out | S6 | |
| F7 | F | Send the reversal's id; resend it like any create | S7 | |
| F8 | F | Pull with `If-None-Match`; a 304 skips the import | S10 | |
| F9 | F | The device checks the F5 worker asked for | none | |

## Server

S6, `pendingReason` in the snapshot:
- [ ] `RecurringItem` in `/v1/snapshot` carries `pendingReason`: the same text `/v1/recurring/due`
      gives as `reason`, or null.
- [ ] Today the app asks `/v1/recurring/due` on every pull while an AUTO recurring is due, which is
      one more request a minute per device.

S7, reversal with a client id:
- [ ] `POST /transactions/{id}/reversal` takes an optional `id`, with S1's rules: new 201, same
      content 200, other content 409, another user's id 404.
- [ ] Today a resent reversal relies on the 409 "Transaction was already reversed", which the app
      counts as done. That breaks if the first reversal was itself reversed in between.

S8, racing edits:
- [ ] Two PATCHes with the same `version` at the same moment: the second fails on `@Version` at
      flush and answers a plain 409 problem+json, so the app shows it as refused with no "On the
      server" value. Map `ObjectOptimisticLockingFailureException` on these four PATCHes to
      `StaleVersionException`, so it answers 409 with the current record like any stale version.
- [ ] Test: two threads, same version, one 200 and one 409 whose body is the record.

S9, migration 019 drift (owner decides):
- [ ] The local dev database had 019 recorded as run without its four `auto_*` columns, and the
      AUTO job failed with `column d.auto_run does not exist`. The columns were added by hand.
- [ ] Applied migrations stay as they are. Migration 020 would repeat the four `ALTER TABLE ...
      ADD COLUMN IF NOT EXISTS` statements, which do nothing on a correct database.
- [ ] Without it, any other database with the same drift needs the same manual fix.

S10, snapshot `ETag` (owner decides):
- [ ] Every device pulls the whole snapshot every minute: 2.3 MB of JSON at 5 000 movements, about
      a tenth gzipped, and 10 times that at 50 000.
- [ ] Spring's `ShallowEtagHeaderFilter` on `/v1/snapshot` hashes the body and answers 304 when
      `If-None-Match` matches. The server still builds the response, but nothing is sent and the
      device skips the import.
- [ ] A cheaper server is a change counter per user, but that touches every write. Start with the
      filter and measure.

S11, compression test:
- [ ] MockMvc skips Tomcat, so nothing checks `server.compression.*`. A `RANDOM_PORT` test asks for
      `/v1/snapshot` with `Accept-Encoding: gzip` and expects `Content-Encoding: gzip`.

## Frontend

F6:
- [ ] Once S6 is deployed, remove the fallback in `lib/store/server.ts` that fills `pendingReason`
      from `/v1/recurring/due`. Keep the null default for older servers.

F7:
- [ ] `makeExplicit` gives reversals an id. The sender treats 200 as done.
- [ ] Keep the "already reversed" case for servers without S7.
- [ ] The F5 move stops looking up a reversed occurrence's movement in a pulled copy, when the
      server supports S7.

F8:
- [ ] Store the snapshot's `ETag` with the copy, and send `If-None-Match` on each pull. A 304 keeps
      the copy and updates "Last synced".
- [ ] A pull for another user, or after `clear()`, sends no `If-None-Match`.

F9, device checks from the F5 report:
- [ ] The Android back button on the move screen. The page's handler exits the app there.
- [ ] Kill the app during a large move, open it, and check the move continues where it stopped.
- [ ] Time the copying phase of a 5 000-movement move on the emulator, and in the browser, where
      each batch saves the whole database to IndexedDB.
- [ ] A move that crosses midnight with an AUTO recurring due: the server's job records it, and the
      final comparison reports "differs". Decide whether the comparison should allow it.

## Still unproven

From plan 3, with no item here:
- More than two devices editing one record at once.
- Snapshot import time past tens of thousands of movements. S10 helps transfer, not import.
- iOS.
