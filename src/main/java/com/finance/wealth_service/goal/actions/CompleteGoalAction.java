package com.finance.wealth_service.goal.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.common.Created;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.common.Leg;
import com.finance.wealth_service.common.Movement;
import com.finance.wealth_service.common.RepeatedCreate;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.goal.dto.CompleteGoalRequest;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.goal.repository.GoalRepository;
import com.finance.wealth_service.transaction.actions.CreateTransactionAction;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;

/** Marks a goal as spent and records its expense in one database transaction. */
@Service
public class CompleteGoalAction {
    private final GoalRepository goals;
    private final BucketRepository buckets;
    private final TransactionRepository transactions;
    private final CreateTransactionAction createTransaction;
    private final TransactionTemplate transactionTemplate;

    public CompleteGoalAction(GoalRepository goals, BucketRepository buckets, TransactionRepository transactions,
                              CreateTransactionAction createTransaction, TransactionTemplate transactionTemplate) {
        this.goals = goals;
        this.buckets = buckets;
        this.transactions = transactions;
        this.createTransaction = createTransaction;
        this.transactionTemplate = transactionTemplate;
    }

    /** A repeat of an earlier completion moves no money. */
    public Created<Goal> execute(AuthenticatedUser user, DeviceId device, UUID goalId, CompleteGoalRequest request) {
        return transactionTemplate.execute(_ -> complete(user, device, goalId, request));
    }

    private Created<Goal> complete(AuthenticatedUser user, DeviceId device, UUID goalId, CompleteGoalRequest request) {
        Goal goal = goals.findOwnedByForUpdate(goalId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Goal not found"));
        if (goal.isCompleted()) {
            if (isRepeat(goal, request)) {
                return Created.repeated(goal);
            }
            throw new ConflictException("Goal is already completed");
        }
        Bucket bucket = buckets.findOwnedBy(goal.getBucketId(), user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Bucket not found"));
        if (bucket.isArchived()) {
            throw new ConflictException("Bucket is archived");
        }
        UUID spentTransactionId = request.expense() == null ? null
                : spend(user, device, bucket, request.completedOn(), request.expense());
        goal.complete(request.completedOn(), spentTransactionId);
        return Created.made(goals.saveAndFlush(goal));
    }

    /** An expense sent without an id cannot be recognised, so it never counts as a repeat. */
    private static boolean isRepeat(Goal goal, CompleteGoalRequest request) {
        if (!goal.getCompletedOn().equals(request.completedOn())) {
            return false;
        }
        return request.expense() == null
                ? goal.getSpentTransactionId() == null
                : request.expense().id() != null && request.expense().id().equals(goal.getSpentTransactionId());
    }

    private UUID spend(AuthenticatedUser user, DeviceId device, Bucket bucket, LocalDate spentOn,
                       CompleteGoalRequest.Expense expense) {
        // The goal is open, so a transaction already using this id is never this completion's.
        RepeatedCreate.of(expense.id(),
                () -> transactions.findOwnedBy(expense.id(), user.subject(), user.issuer()),
                () -> transactions.existsById(expense.id()),
                _ -> false,
                "Transaction");
        String description = expense.description() == null ? bucket.getName() : expense.description();
        return createTransaction.execute(new Movement(expense.id(), user,
                new Leg(bucket.getAccountId(), bucket.getId()), null, expense.amount(), expense.category(),
                spentOn, description, null, null, device)).getId();
    }
}
