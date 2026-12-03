import { AMOUNT_MIN, AMOUNT_MAX, TOP_UP_AMOUNT, CATEGORIES } from './config.js';
import { money, pickIndex, today } from './uuid.js';

function movement(kind, amount, category, description) {
  return {
    kind: kind,
    bucketId: null,
    body: {
      fromAccountId: null,
      fromBucketId: null,
      toAccountId: null,
      toBucketId: null,
      transactionAmount: amount,
      category: category,
      occurredAt: today(),
      description: description,
    },
  };
}

function randomAmount() {
  return money(AMOUNT_MIN, AMOUNT_MAX);
}

export function income(user, amount) {
  const m = movement('INCOME', amount || TOP_UP_AMOUNT, 'OTHER', 'k6 income');
  m.body.toAccountId = user.accounts[pickIndex(user.accounts.length)];
  return m;
}

export function expense(user, amount) {
  const m = movement('EXPENSE', amount || randomAmount(), CATEGORIES[pickIndex(CATEGORIES.length)], 'k6 expense');
  m.body.fromAccountId = user.accounts[pickIndex(user.accounts.length)];
  return m;
}

export function accountTransfer(user, amount) {
  const m = movement('TRANSFER', amount || randomAmount(), 'OTHER', 'k6 account transfer');
  m.body.fromAccountId = user.accounts[0];
  m.body.toAccountId = user.accounts[user.accounts.length - 1];
  return m;
}

export function allocateToBucket(user, amount) {
  const bucket = user.buckets[pickIndex(user.buckets.length)];
  const m = movement('ALLOCATE', amount || randomAmount(), 'INVESTMENT', 'k6 allocate');
  m.bucketId = bucket.id;
  m.body.fromAccountId = bucket.accountId;
  m.body.toBucketId = bucket.id;
  return m;
}

export function releaseFromBucket(bucket, amount) {
  const m = movement('RELEASE', amount || randomAmount(), 'INVESTMENT', 'k6 release');
  m.bucketId = bucket.id;
  m.body.fromBucketId = bucket.id;
  m.body.toAccountId = bucket.accountId;
  return m;
}
