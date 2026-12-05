package com.finance.wealth_service.snapshot.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.finance.wealth_service.account.AccountType;
import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.recurring.entity.Recurring;
import com.finance.wealth_service.recurring.entity.RecurringFrequency;
import com.finance.wealth_service.recurring.entity.RecurringMode;
import com.finance.wealth_service.recurring.entity.RecurringSkip;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import com.finance.wealth_service.transaction.entity.TransactionType;
import com.finance.wealth_service.valuation.entity.AccountValuation;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Everything one user owns, in one answer: the app rebuilds its copy from it.
 * Archived buckets are included. Amounts are text ("1100.00") so no cent is lost.
 */
public record SnapshotResponse(
        List<AccountItem> accounts,
        List<BucketItem> buckets,
        List<GoalItem> goals,
        List<TransactionItem> transactions,
        List<ValuationItem> valuations,
        List<RecurringItem> recurring,
        List<SkipItem> skips) {

    public record AccountItem(
            UUID id,
            Long version,
            String name,
            AccountType type,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal currentAmount) {

        public static AccountItem from(Account a) {
            return new AccountItem(a.getId(), a.getVersion(), a.getName(), a.getType(), a.getCurrentAmount());
        }
    }

    public record BucketItem(
            UUID id,
            Long version,
            UUID accountId,
            String name,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal currentAmount,
            boolean archived) {

        public static BucketItem from(Bucket b) {
            return new BucketItem(b.getId(), b.getVersion(), b.getAccountId(), b.getName(),
                    b.getCurrentAmount(), b.isArchived());
        }
    }

    public record GoalItem(
            UUID id,
            Long version,
            UUID bucketId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal goalAmount,
            LocalDate goalObjective) {

        public static GoalItem from(Goal g) {
            return new GoalItem(g.getId(), g.getVersion(), g.getBucketId(), g.getGoalAmount(), g.getGoalObjective());
        }
    }

    public record TransactionItem(
            UUID id,
            UUID fromAccountId,
            UUID fromBucketId,
            UUID toAccountId,
            UUID toBucketId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal transactionAmount,
            TransactionType type,
            TransactionCategory category,
            LocalDate occurredAt,
            String description,
            UUID reversalOf,
            UUID recurringId,
            LocalDate occurrenceOn,
            UUID deviceId,
            Instant createdAt) {

        public static TransactionItem from(Transaction t) {
            return new TransactionItem(t.getId(),
                    t.getProviderAccountId(), t.getSourceBucketId(),
                    t.getDestinationAccountId(), t.getDestinationBucketId(),
                    t.getTransactionAmount(), t.getType(), t.getCategory(),
                    t.getOccurredAt(), t.getDescription(),
                    t.getReversalOf(), t.getRecurringId(), t.getOccurrenceOn(),
                    t.getDeviceId(), t.getCreatedAt());
        }
    }

    public record ValuationItem(
            UUID id,
            UUID accountId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal value,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal investedMoney,
            LocalDate valuedAt) {

        public static ValuationItem from(AccountValuation v) {
            return new ValuationItem(v.getId(), v.getAccountId(), v.getValue(), v.getInvestedMoney(), v.getValuedAt());
        }
    }

    public record RecurringItem(
            UUID id,
            Long version,
            String name,
            UUID fromAccountId,
            UUID fromBucketId,
            UUID toAccountId,
            UUID toBucketId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal transactionAmount,
            TransactionType type,
            TransactionCategory category,
            RecurringFrequency frequency,
            int day,
            LocalDate startsOn,
            LocalDate endsOn,
            RecurringMode mode,
            LocalDate nextOn) {

        public static RecurringItem from(Recurring r) {
            return new RecurringItem(r.getId(), r.getVersion(), r.getName(),
                    r.getProviderAccountId(), r.getSourceBucketId(),
                    r.getDestinationAccountId(), r.getDestinationBucketId(),
                    r.getTransactionAmount(), r.getType(), r.getCategory(),
                    r.getFrequency(), r.getDay(), r.getStartsOn(), r.getEndsOn(),
                    r.getMode(), r.getNextOn());
        }
    }

    public record SkipItem(UUID recurringId, LocalDate occurrenceOn) {

        public static SkipItem from(RecurringSkip s) {
            return new SkipItem(s.getRecurringId(), s.getOccurrenceOn());
        }
    }
}
