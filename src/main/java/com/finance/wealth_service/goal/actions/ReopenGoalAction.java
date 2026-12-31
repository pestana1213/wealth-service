package com.finance.wealth_service.goal.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.goal.repository.GoalRepository;
import com.finance.wealth_service.transaction.actions.ReverseTransactionAction;
import com.finance.wealth_service.transaction.dto.ReverseTransactionRequest;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;

/** Reopens a goal and gives its money back, unless its expense was already reversed. */
@Service
public class ReopenGoalAction {
    private final GoalRepository goals;
    private final BucketRepository buckets;
    private final TransactionRepository transactions;
    private final ReverseTransactionAction reverseTransaction;
    private final TransactionTemplate transactionTemplate;

    public ReopenGoalAction(GoalRepository goals, BucketRepository buckets, TransactionRepository transactions,
                            ReverseTransactionAction reverseTransaction, TransactionTemplate transactionTemplate) {
        this.goals = goals;
        this.buckets = buckets;
        this.transactions = transactions;
        this.reverseTransaction = reverseTransaction;
        this.transactionTemplate = transactionTemplate;
    }

    /** A null {@code on} dates the reversal today. */
    public void execute(AuthenticatedUser user, DeviceId device, UUID goalId, LocalDate on) {
        transactionTemplate.executeWithoutResult(_ -> reopen(user, device, goalId, on));
    }

    private void reopen(AuthenticatedUser user, DeviceId device, UUID goalId, LocalDate on) {
        Goal goal = goals.findOwnedByForUpdate(goalId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Goal not found"));
        if (!goal.isCompleted()) {
            return;
        }
        Bucket bucket = buckets.findOwnedBy(goal.getBucketId(), user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Bucket not found"));
        if (bucket.isArchived()) {
            throw new ConflictException("Bucket is archived");
        }
        UUID spentTransactionId = goal.getSpentTransactionId();
        if (spentTransactionId != null && !transactions.existsByReversalOf(spentTransactionId)) {
            reverseTransaction.execute(user, device, spentTransactionId, new ReverseTransactionRequest(on));
        }
        goal.reopen();
        goals.saveAndFlush(goal);
    }
}
