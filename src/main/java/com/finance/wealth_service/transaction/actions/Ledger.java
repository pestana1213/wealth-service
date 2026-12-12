package com.finance.wealth_service.transaction.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.common.Leg;
import com.finance.wealth_service.common.Movement;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.InvalidRequestException;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The only place that moves money. Balances and the history row commit in one
 * database transaction.
 *
 * <p>An account may go below zero, as a credit card or a debit balance does. A
 * bucket may not, because it is a share of money held in the accounts, so that
 * movement gets a 400.
 *
 * <p>Rows are locked with {@code FOR UPDATE NOWAIT}, accounts before buckets and
 * each group in UUID order, so two movements cannot deadlock. A row already
 * locked fails the movement at once and the caller answers 409. Each balance is
 * written with {@code saveAndFlush}, so its UPDATE runs at that line, and a later
 * failure still rolls the whole movement back.
 */
@Service
public class Ledger {
    private final AccountRepository accounts;
    private final BucketRepository buckets;
    private final TransactionRepository transactions;
    private final TransactionTemplate transactionTemplate;

    public Ledger(AccountRepository accounts, BucketRepository buckets,
                  TransactionRepository transactions, TransactionTemplate transactionTemplate) {
        this.accounts = accounts;
        this.buckets = buckets;
        this.transactions = transactions;
        this.transactionTemplate = transactionTemplate;
    }

    public Transaction post(Movement movement) {
        return transactionTemplate.execute(_ -> {
            Map<UUID, Account> lockedAccounts = lockAccounts(movement);
            Map<UUID, Bucket> lockedBuckets = lockBuckets(movement);
            requireBucketInAccount(movement.from(), lockedBuckets);
            requireBucketInAccount(movement.to(), lockedBuckets);
            applyToAccounts(movement, lockedAccounts);
            applyToBuckets(movement, lockedBuckets);
            Transaction transaction = new Transaction(
                    movement.id(), ownerOf(lockedAccounts),
                    accountOf(movement.from()), accountOf(movement.to()),
                    bucketOf(movement.from()),  bucketOf(movement.to()),
                    movement.amount(), movement.type(), movement.category(),
                    movement.occurredAt(), movement.description(), movement.reversalOf());
            if (movement.occurrence() != null) {
                transaction.linkToRecurring(movement.occurrence().recurringId(), movement.occurrence().on());
            }
            if (movement.device() != null) {
                transaction.recordedOn(movement.device());
            }
            return transactions.saveAndFlush(transaction);
        });
    }

    private static UUID ownerOf(Map<UUID, Account> lockedAccounts) {
        return lockedAccounts.values().stream().findFirst()
                .map(Account::getUserId)
                .orElseThrow(() -> new InvalidRequestException("A movement needs an account"));
    }

    private Map<UUID, Account> lockAccounts(Movement movement) {
        AuthenticatedUser owner = movement.owner();
        Map<UUID, Account> locked = new HashMap<>();
        Stream.of(accountOf(movement.from()), accountOf(movement.to()))
                .filter(Objects::nonNull).distinct().sorted()
                .forEach(id -> locked.put(id, accounts.findOwnedByForUpdate(id, owner.subject(), owner.issuer())
                        .orElseThrow(() -> new InvalidRequestException("Account not found"))));
        return locked;
    }

    private Map<UUID, Bucket> lockBuckets(Movement movement) {
        AuthenticatedUser owner = movement.owner();
        Map<UUID, Bucket> locked = new HashMap<>();
        Stream.of(bucketOf( movement.from()), bucketOf(movement.to()))
                .filter(Objects::nonNull).distinct().sorted()
                .forEach(id -> locked.put(id, buckets.findOwnedByForUpdate(id, owner.subject(), owner.issuer())
                        .orElseThrow(() -> new InvalidRequestException("Bucket not found"))));
        return locked;
    }

    private void applyToAccounts(Movement movement, Map<UUID, Account> locked) {
        UUID sourceId = accountOf(movement.from());
        UUID destinationId = accountOf(movement.to());
        if (Objects.equals(sourceId, destinationId)) {
            return;
        }
        Account source = locked.get(sourceId);
        Account destination = locked.get(destinationId);
        if (source != null) {
            source.setCurrentAmount(source.getCurrentAmount().subtract(movement.amount()));
            accounts.saveAndFlush(source);
        }
        if (destination != null) {
            destination.setCurrentAmount(destination.getCurrentAmount().add(movement.amount()));
            accounts.saveAndFlush(destination);
        }
    }

    private void applyToBuckets(Movement movement, Map<UUID, Bucket> locked) {
        UUID sourceId = bucketOf(movement.from());
        UUID destinationId = bucketOf(movement.to());
        if (Objects.equals(sourceId, destinationId)) {
            return;
        }
        Bucket source = locked.get(sourceId);
        Bucket destination = locked.get(destinationId);
        if (source != null) {
            BigDecimal left = source.getCurrentAmount().subtract(movement.amount());
            if (left.compareTo(BigDecimal.ZERO) < 0) {
                throw new InvalidRequestException(
                        "Final Value from source bucket can't be less than 0");
            }
            source.setCurrentAmount(left);
            buckets.saveAndFlush(source);
        }
        if (destination != null) {
            destination.setCurrentAmount(destination.getCurrentAmount().add(movement.amount()));
            buckets.saveAndFlush(destination);
        }
    }

    private static UUID accountOf(Leg leg) { return leg == null ? null : leg.accountId(); }

    private static UUID bucketOf(Leg leg)  { return leg == null ? null : leg.bucketId(); }

    private static void requireBucketInAccount(Leg leg, Map<UUID, Bucket> locked) {
        if (leg == null || leg.bucketId() == null) return;
        Bucket bucket = locked.get(leg.bucketId());
        if (!bucket.getAccountId().equals(leg.accountId())) {
            throw new ConflictException(
                    "Bucket is no longer in that account; retry");
        }
    }

}
