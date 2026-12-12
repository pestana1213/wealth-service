package com.finance.wealth_service.transaction.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;

import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.port.BucketPort;
import com.finance.wealth_service.common.Created;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.common.RepeatedCreate;
import com.finance.wealth_service.observability.TransactionOutcome;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.transaction.dto.CreateTransactionRequest;
import com.finance.wealth_service.common.Leg;
import com.finance.wealth_service.common.Movement;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.InvalidRequestException;
import com.finance.wealth_service.exception.WealthException;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.Optional;

/**
 * The database transaction lives in the {@link Ledger}, so the exception
 * translation here runs after it has rolled back.
 */
@Service
public class CreateTransactionAction {
    private final Ledger ledger;
    private final BucketPort bucketPort;
    private final WealthMetrics metrics;
    private final TransactionRepository transactions;

    public CreateTransactionAction(Ledger ledger, WealthMetrics metrics, BucketPort bucketPort,
                                   TransactionRepository transactions) {
        this.ledger = ledger;
        this.bucketPort = bucketPort;
        this.metrics = metrics;
        this.transactions = transactions;
    }

    /** A repeat of an earlier create with the same id moves no money and is not counted again. */
    public Created<Transaction> execute(AuthenticatedUser user, DeviceId device, CreateTransactionRequest request) {
        Optional<Transaction> repeat = RepeatedCreate.of(request.id(),
                () -> transactions.findOwnedBy(request.id(), user.subject(), user.issuer()),
                () -> transactions.existsById(request.id()),
                stored -> sameContent(request, stored),
                "Transaction");
        if (repeat.isPresent()) {
            return Created.repeated(repeat.get());
        }
        return Created.made(record(() -> {
            Leg from = resolve(user, request.fromAccountId(), request.fromBucketId());
            Leg to   = resolve(user, request.toAccountId(),   request.toBucketId());
            return post(new Movement(request.id(), user, from, to, request.transactionAmount(), request.category(),
                    request.occurredAt(), request.description(), null, null, device));
        }));
    }

    /** A reversal or a confirmed occurrence is never what a plain create made. */
    private static boolean sameContent(CreateTransactionRequest request, Transaction stored) {
        return stored.getReversalOf() == null && stored.getRecurringId() == null
                && RepeatedCreate.sameSide(request.fromAccountId(), request.fromBucketId(),
                        stored.getProviderAccountId(), stored.getSourceBucketId())
                && RepeatedCreate.sameSide(request.toAccountId(), request.toBucketId(),
                        stored.getDestinationAccountId(), stored.getDestinationBucketId())
                && RepeatedCreate.sameAmount(request.transactionAmount(), stored.getTransactionAmount())
                && stored.getCategory() == request.category()
                && stored.getOccurredAt().equals(request.occurredAt())
                && Objects.equals(stored.getDescription(), request.description());
    }

    public Transaction execute(Movement movement) {
        return record(() -> post(movement));
    }

    private Transaction post(Movement movement) {
        if (movement.from() == null && movement.to() == null)
            throw new InvalidRequestException("A movement needs an origin or a destination");
        if (Objects.equals(movement.from(), movement.to()))
            throw new InvalidRequestException("Origin and destination are the same");
        return ledger.post(movement);
    }

    private Transaction record(Supplier<Transaction> attempt) {
        long started = System.nanoTime();
        try {
            Transaction created = attempt.get();
            metrics.recordTransaction(TransactionOutcome.CREATED, System.nanoTime() - started);
            return created;
        } catch (PessimisticLockingFailureException exception) {
            metrics.recordTransaction(TransactionOutcome.CONFLICT, System.nanoTime() - started);
            throw new ConflictException(
                    "Account or bucket is busy; retry the transaction", exception);
        } catch (OptimisticLockingFailureException exception) {
            metrics.recordTransaction(TransactionOutcome.CONFLICT, System.nanoTime() - started);
            throw new ConflictException(
                    "Balance changed concurrently; retry the transaction", exception);
        } catch (WealthException exception) {
            metrics.recordTransaction(TransactionOutcome.INVALID, System.nanoTime() - started);
            throw exception;
        }
    }

    private Leg resolve(AuthenticatedUser user, UUID accountId, UUID bucketId) {
        if (accountId != null && bucketId != null)
            throw new InvalidRequestException("Give an account or a bucket, not both");
        if (bucketId != null) {
            Bucket bucket = bucketPort.findOwnedBy(bucketId, user.subject(), user.issuer())
                    .orElseThrow(() -> new InvalidRequestException("Bucket not found"));
            return new Leg(bucket.getAccountId(), bucketId);
        }
        return accountId == null ? null : new Leg(accountId, null);
    }

}
