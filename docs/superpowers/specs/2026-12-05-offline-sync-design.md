# Offline sync: server mode that keeps working when the server is off

Date: 2026-12-05
Status: approved direction, level 2. Server changes S1 to S5 built; frontend in progress. PRs and
status: `../plans/2026-12-05-plan-3-offline-sync.md`.

A self-hosted user keeps using the app while the server is off: sees everything, records movements
and edits, and the app catches up when the server returns. Several devices can share a server.

## Decisions

| Decision | Reason |
| --- | --- |
| Level 2: offline changes replayed | Not a read-only cache, and not automatic multi-master merging. |
| Every mode keeps a full SQLite copy and screens read only it; the server is the authority and the copy is rebuilt from it after every sync | One read path. "On this device" is the same copy with no server. |
| One database per place: one local, one per server address | Switching modes never mixes data. |
| Every write goes to the device copy and an outbox, online or not | One write path, no code that runs only during outages. `LocalStore` refuses at once what the server refuses. |
| Outbox entry `{ id, call, args, queuedAt, basedOn? }`, sent oldest first | Same shape as a parity step. An entry leaves on success or "already have it", so resends are idempotent. |
| A refused entry goes to a "Couldn't sync" list with its reason; entries that depend on it follow | Nothing disappears silently. The person can redo or discard. |
| Updates carry the version they were based on; a mismatch is a conflict shown with both values | Accounts, buckets, goals and recurrings already have `@Version`. Creates, movements, confirms and skips need none. |
| Pull the whole snapshot after sending, on open, on foreground and every minute | Personal data is thousands of rows. Deltas wait for a measurement. |
| On rebuild, one `balance_adjustments` row per account and bucket for what history does not explain | The server keeps no adjustment history; the device invariant must hold. |
| The server records AUTO occurrences in server mode; devices never do | Two devices must not record the same occurrence. |
| Web may need a sign-in after a long outage; the outbox waits | Web sessions have no offline refresh token. Android keeps its refresh token. |

Connection state: `{ state: 'online' | 'offline' | 'syncing', waiting, refused, lastSyncedAt? }`,
shown as a small indicator that opens the list.

## Server changes

Each keeps today's API working for clients that send none of the new fields.

1. S1: creates accept a client id; a repeat returns the existing record.
2. S2: reversal, confirm, skip and reschedule take an explicit date or occurrence instead of
   `LocalDate.now()`; a repeated confirm or skip answers "already done".
3. S3: PATCH takes the expected version and answers 409 with the current record.
4. S4: `GET /v1/snapshot` and `X-Device-Id` kept on created rows.
5. S5: the AUTO job, idempotent through the unique recurring and occurrence key. In the 2026-12-05
   code `RecordAutoOccurrencesAction` was empty. Built as an hourly job plus a run at startup.

## Moving "On this device" data to a server

Plan 3, F5. Needs S1 with ids on reversals, S2 and F2.

Sign in, preview what will be sent, then replay through the outbox with the device's ids: accounts
at their opening balance (the sum of their adjustments; adjustment dates are lost), buckets, goals,
recurrings, every movement on its original date, valuations. An interrupted move runs again and
client ids make resends harmless. Only into an empty server account, since merging would duplicate
accounts. Afterwards the device is in server mode and the local database stays untouched.

Non-goals: merging into a server account that has data, real-time push, field-level merge, iOS.

Anti-goals: an offline change lost without telling the person; a replayed change on another date;
two devices recording one AUTO occurrence; an offline-only code path.
