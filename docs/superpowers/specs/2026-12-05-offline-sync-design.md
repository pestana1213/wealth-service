# Offline sync: server mode that keeps working when the server is off

Date: 2026-12-05
Status: approved direction (level 2), details below

## Intent

A person who runs their own wealth-service should keep using the app when the
server is switched off, asleep or unreachable: see everything, and record
movements and edits. When the server is back, the app catches up on its own.
Several devices (a phone and a browser, say) can use the same server.

## Decisions taken

- **Level 2: offline changes, replayed.** Not a read-only cache (level 1 is
  only the first step), and not automatic multi-master merging (level 3).
- **Several devices per server** are expected.
- **The server records AUTO recurring transactions** in server mode. Devices
  never do; they show what the server recorded.

## The model

Every mode keeps a full copy of the data in SQLite on the device and the
screens always read that copy. "On this device" is a copy with no server.
"On my server" is the same copy, kept in step with the server. The server is
the authority: after every sync the device copy is rebuilt from it.

One database per place: one for "On this device", one per server address.
Switching modes never mixes them.

### Writes go through an outbox, online or not

A change is applied to the device copy (so `LocalStore` refuses anything the
server's rules refuse, at once, as today) and appended to the outbox:

```
OutboxEntry = { id: uuidv7, call: WealthStore method, args, queuedAt, basedOn?: version }
```

The shape is a parity-scenario step: a store method and its arguments, with
ids made on the device. When the server is reachable the outbox is sent
oldest first, which online means within a second. One write path, used all the
time; no offline-only code that runs only during outages.

An entry leaves the outbox when the server accepts it, or answers that it
already has it. Sending is idempotent: a crash anywhere, or a retry, sends
the same entry again and the server returns the same result.

### Refused entries

If the server refuses an entry (another device spent the bucket's money,
archived it, or edited the same record), the entry moves to a "Couldn't sync"
list with its original details and the reason. Sending carries on with the
rest. An entry that depended on a refused one is refused in turn and lands
on the same list. The person can redo an entry (it opens the same form,
filled in) or discard it. Nothing disappears silently.

### Edits from two devices

Accounts, buckets, goals and recurrings already carry a `@Version` on the
server. An update entry carries the version its device copy had (`basedOn`).
If the server's version moved on, the update is refused as a conflict and the
list shows both values. Creations, movements, confirms and skips need no
version: creations have fresh ids, movements are added to history, and
confirm/skip name their occurrence.

### Pulling

After sending, and when the app opens, returns to the foreground, or every
minute while it is open, the device downloads the user's whole data with one
call and replaces its copy in one transaction. Personal data is thousands of
rows; deltas wait until a measurement says they are needed.

The server sets balances directly and keeps no adjustment history. When
rebuilding, the device writes one `balance_adjustments` row per account and
bucket for the part its history does not explain, so the device's invariant
(cached balance = adjustments + transactions) holds.

### Connection state

```
Sync = { state: 'online' | 'offline' | 'syncing', waiting: number, refused: number, lastSyncedAt?: string }
```

Shown as a small indicator: "Offline, 3 changes waiting", "Syncing",
"2 changes couldn't sync". Tapping it opens the list.

### Signing in

Web sessions have no offline refresh token, so after a long outage the web
app may need a sign-in before it can send. The outbox waits. Android keeps
its refresh token.

## What the server must change

Found in the code on 2026-12-05:

1. **Ids from the client.** Entities use `@GeneratedValue(strategy =
   GenerationType.UUID)`. Every create accepts an optional client id; a
   create whose id already exists for the same user returns the existing
   record (200) instead of a duplicate or an error. Ids from another user
   are refused.
2. **No "today" on the server for replayed actions.** `LocalDate.now()`
   decides the reversal date (`ReverseTransactionAction`), which occurrence a
   confirm or skip applies to (`ConfirmOccurrenceAction`,
   `SkipOccurrenceAction`), and the reschedule point
   (`UpdateRecurringAction`). Each takes an explicit date or occurrence from
   the request; without one it behaves as today. Confirming or skipping an
   occurrence that is already confirmed or skipped answers "already done"
   (idempotent), not an error.
3. **Optimistic updates.** PATCH endpoints accept the expected version and
   answer 409 with the current record when it does not match.
4. **`GET /v1/snapshot`**: every account, bucket (archived included), goal,
   movement, valuation, recurring and skip of the user, with versions, in one
   response.
5. **Which device.** Requests carry `X-Device-Id`; rows created through the
   API keep it, so the history can say which device recorded a movement.
6. **The AUTO job.** `RecordAutoOccurrencesAction` is an empty class and
   nothing is scheduled. Implement it as a daily job plus a run on startup,
   idempotent through the existing unique (recurring, occurrence) key.

Each change keeps today's API working for clients that do not send the new
fields, so the current app keeps working while the new one rolls out.

## Moving from "On this device" to a server

Planned after the outbox (plan 3, F5). Device mode has no account, so
"moving" means: sign in to the server, then upload the device's data into
that server account, after which the device works in server mode like any
other.

1. Sign in to the server; "Move my data to this server".
2. Show what will be sent (accounts, movements, date range), as backup
   import does.
3. Replay through the outbox, keeping the device's ids: accounts with their
   opening balance (the sum of their balance adjustments; the server keeps no
   adjustment history, so adjustment dates are not kept), then buckets, goals
   and recurrings, then every movement on its original date (confirms and
   skips by `occurrenceOn`, reversals with their date), then valuations.
4. Interrupted: run it again. Client ids make every resend answer "already
   have it".
5. Done: the device switches to server mode with that server's copy. The
   local-mode database stays, untouched, as after any mode switch.

Only into an empty server account: merging two histories would duplicate
accounts and give balances that mean nothing. If the account has data, the
app says so and stops.

Needs S1 (client ids, including an id on reversals), S2 (explicit dates) and
F2 (the outbox).

## Non-goals

- Merging "On this device" data into a server that already has data. Moving
  it into an **empty** server account is planned (see below).
- Real-time push between devices. Pulling every minute while open is enough.
- Field-level merging of concurrent edits. A conflict goes to the list.
- iOS.

## Anti-goals

- A change made offline that is lost without the person being told.
- A replayed change landing on a different date than the one it was made on.
- Two devices recording the same AUTO occurrence.
- An offline-only code path that normal use never exercises.
