# Spent goals: completion, photos and the Achieved view

Date: 2026-12-31
Status: approved, in progress. Backend ships before the app.

A goal exists to be spent. Today "reached" is only `bucket balance >= goal amount`, so nothing is
kept: spending the money undoes the goal, and archiving the bucket hides it. A goal now gets
**Mark as spent**: the money leaves the bucket as a normal expense, and the goal moves to an
Achieved view where it keeps photos.

## Decisions

| Decision | Reason |
| --- | --- |
| The goal owns its completion (`completed_on`, `spent_transaction_id`) | One record, reopened by clearing it. A separate achievement record would be two records for one fact. |
| Completion is a tap, never automatic | Any transfer, edit, reversal or AUTO movement can reach a goal for a moment. |
| Completing records an expense from the bucket, through `CreateTransactionAction` and the `Ledger` | Totals, the bucket and its other goals stop counting the money with no rule of their own. |
| The expense is optional | Money already spent and recorded must not count twice. |
| One call does both, in one database transaction | One outbox entry, taken or refused whole. |
| A goal need not be reached to be completed | Spending recorded first lowers the balance. |
| Reopening reverses the expense, unless it was reversed already | The money comes back once. Reversing from History leaves the goal achieved. |
| Photos are rows in Postgres (`bytea`), sent as base64 JSON | Two replicas share no disk and there is no object store. JSON fits the app's request code, CORS and CSP (`img-src data:`). |
| The snapshot carries photo ids only | Every device pulls it each minute. |
| The app keeps photo bytes in files, never in SQLite or the outbox | The browser rewrites the whole database on each write, and each pull replaces its tables. |
| Photos are accepted on any goal; the app shows them on completed ones | A reopened goal keeps its photos, and a move can replay them. |

## Server contract

Migration `020-goal-completion.sql`:

- `goals.completed_on DATE`, `goals.spent_transaction_id UUID UNIQUE REFERENCES transactions(id)`,
  and a check that a spent transaction implies a completion date.
- `goal_photos(id UUID PK, goal_id UUID NOT NULL REFERENCES goals ON DELETE CASCADE, data BYTEA NOT
  NULL, created_at TIMESTAMPTZ NOT NULL)`, indexed on `goal_id`.

| Call | Behaviour |
| --- | --- |
| `POST /goals/{goalId}/completion` `{ completedOn, expense?: { id?, amount, category, description? } }` | 201 with the goal. The expense goes from the goal's bucket to nowhere, on `completedOn`, with `X-Device-Id`. `description` defaults to the bucket's name. |
| `DELETE /goals/{goalId}/completion?on=yyyy-mm-dd` | 204. `on` dates the reversal and defaults to today. An open goal answers 204 and changes nothing. |
| `GET /goals/completed` | `[{ id, bucketId, bucketName, bucketArchived, goalAmount, goalObjective, completedOn, spentAmount, photos: [photoId], version }]`, latest `completedOn` first, then id. Archived buckets included. `spentAmount` is null with no expense or a reversed one. Photos oldest first. |
| `POST /goals/{goalId}/photos` `{ id?, data }` | 201 `{ id, goalId, createdAt }`; a repeat with the same id, goal and bytes answers 200. |
| `GET /goals/{goalId}/photos/{photoId}` | `{ id, goalId, createdAt, data }` |
| `DELETE /goals/{goalId}/photos/{photoId}` | 204, or 404. |
| `GET /dashboard`, `GET /accounts` views | Leave completed goals out. |
| `GET /v1/snapshot` | Goals gain `completedOn` and `spentTransactionId`. New list `goalPhotos: [{ id, goalId, createdAt }]`, never the bytes. |
| `CreateGoalResponse` | Gains `completedOn` and `spentTransactionId`. |

Refusals (existing exception types, RFC 9457 details):

| Case | Answer |
| --- | --- |
| Goal missing or another user's | 404 `Goal not found` |
| Photo missing, or not that goal's | 404 `Photo not found` |
| Complete a completed goal: same `completedOn` and same expense id (or neither has one) | 200 with the goal, no money moved |
| Complete a completed goal otherwise | 409 `Goal is already completed` |
| Complete or reopen when the bucket is archived | 409 `Bucket is archived` |
| Expense id already used by the caller / by someone else | 409 / 404, as `RepeatedCreate` does. `execute(Movement)` does not check this, so completion must. |
| Expense above the bucket's balance | The ledger's 400 |
| Reopen when the bucket changed account | `ReverseTransactionAction`'s 409 |
| `completedOn` or `on` in the future; amount not positive or over 2 decimals; description over 255 | 400 |
| Photo over 1 048 576 bytes decoded, or not JPEG (`FF D8 FF`) | 400 |
| An 11th photo | 409 `Goal already has 10 photos` |

Completing and reopening each raise the goal's version by one. Photos do not. Deleting a completed
goal removes its photos and leaves the expense. Listing and the snapshot must never load `data`.

## App contract

```ts
// lib/types.ts
type Completion = {
  completedOn: string;
  expense?: { id?: string; amount: string; category: Category; description?: string };
};
type CompletedGoal = {
  id: string; bucketId: string; bucketName: string; bucketArchived: boolean;
  goalAmount: string | number; goalObjective: string | null; completedOn: string;
  spentAmount: string | number | null; photos: string[]; version?: number;
};

// lib/store/types.ts, WealthStore
completedGoals(): Promise<CompletedGoal[]>;                          // a read
completeGoal(goalId: string, body: Completion): Promise<void>;
reopenGoal(goalId: string, body?: { on?: string }): Promise<void>;
createGoalPhoto(goalId: string, input: { id?: string }): Promise<void>;
deleteGoalPhoto(goalId: string, photoId: string): Promise<void>;

// lib/local/photo-files.ts: photo bytes as base64 JPEG, one place per database name
interface PhotoFiles {
  put(id: string, data: string): Promise<void>;
  get(id: string): Promise<string | null>;
  keep(ids: readonly string[]): Promise<void>;                       // deletes every other file
}
openPhotoFiles(name: string): Promise<PhotoFiles>;                   // Filesystem on Android, IndexedDB on the web
memoryPhotoFiles(): PhotoFiles;                                      // tests

// lib/store/index.ts
openLocalFiles(): Promise<PhotoFiles>;                               // the device database's
openServerFiles(url?: string): Promise<PhotoFiles>;                  // that server copy's

// lib/photos.ts: the only code screens use for photo bytes
type Photos = {
  add(goalId: string, file: Blob): Promise<void>;                    // shrink, keep the bytes, then createGoalPhoto
  src(goalId: string, photoId: string): Promise<string | null>;      // data: URL; null when offline and never fetched
};
currentPhotos(): Photos;
```

- **SQLite, migration 5:** nullable `goals.completed_on` and `goals.spent_transaction_id`; table
  `goal_photos(id, goal_id, created_at, updated_at, deleted_at)`, in `TABLES` right after `goals`.
  Goals are inserted before transactions, so `spent_transaction_id` has no foreign key here.
- **Local rules** refuse what the server refuses, with the same statuses.
- **Explicit writes:** `completeGoal` gets the expense's id and description (the bucket's name) from
  the copy, `reopenGoal` its date, `createGoalPhoto` its id.
- **Outbox:** a photo entry holds ids only; the HTTP store reads the bytes when it sends, and refuses
  with a 404 `ApiError` if they are gone. A refused `completeGoal` takes later entries naming its
  expense with it, and a refused `createGoalPhoto` those naming its photo.
- **Photo files:** bytes are saved before the row. A photo's bytes never change, so a cached one is
  never stale. On open, files named neither by `goal_photos` nor by any outbox entry are deleted.
  Signing out deletes them all.
- **Shrinking:** longest side 1600 px, JPEG, stepping quality down to at most 500 KB. Re-encoding
  drops EXIF, location included.
- **Snapshot:** a server without `goalPhotos` or `completedOn` still imports.
- **Backup:** version 2 adds `photos: { [id]: base64 }`. Version 1 files still import, with
  `goal_photos` empty. A photo whose bytes are missing is left out of `photos`.
- **Move to a server:** a goal's linked expense replays as `completeGoal` at its place in the history,
  with its own id, amount, category and description. A completion without an expense replays before
  archiving. Photo bytes are copied to the server's files, then `createGoalPhoto` is queued.

## Screens

- **Bucket sheet:** each goal has "Mark as spent", prominent once reached. The form asks for the
  amount (goal amount, at most the bucket's balance), date, category, and "I already recorded this
  spending", which hides the amount and category and is preselected when the bucket is empty.
- **After saving:** the achievement's sheet opens, congratulates and offers photos.
- **Buckets tab:** two views, Buckets and Achieved (`#finalidades/conquistas`), like History's.
  Achieved lists cards with cover photo, bucket name, amount spent (or the goal's) and date.
- **Achievement sheet:** photos with add and remove, reopen, delete. Reopen says the money comes back;
  delete says the photos go and the expense stays. Both ask first. Reopen is hidden for an archived
  bucket.
- The archive warning no longer says that completed goals go with the bucket. All text in en and pt.

## Known limits

- Entries are sent in order, so a slow photo upload delays the changes behind it. The app gives a
  large body more than its usual 20 s, or a slow network would never finish it.
- 100 photos of 440 KB make a backup of 59 MB. Written in one call it ran Android out of memory, so
  the app writes it in pieces.
- Photos are only as safe as the Postgres backup.
