package com.finance.wealth_service.transaction.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.port.BucketPort;

import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.common.Leg;
import com.finance.wealth_service.common.Movement;
import com.finance.wealth_service.transaction.dto.ReverseTransactionRequest;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Undoes a transaction by recording its mirror image, so the history keeps both
 * rows. The mirror goes through {@link CreateTransactionAction} like any movement.
 */
@Service
public class ReverseTransactionAction {
    private final TransactionRepository transactions;
    private final CreateTransactionAction createTransaction;
    private final BucketPort buckets;

    public ReverseTransactionAction(TransactionRepository transactions, CreateTransactionAction createTransaction,
                                    BucketPort buckets) {
        this.transactions = transactions;
        this.createTransaction = createTransaction;
        this.buckets = buckets;
    }

    public Transaction execute(AuthenticatedUser user, DeviceId device, UUID transactionId,
                               ReverseTransactionRequest request) {
        LocalDate occurredAt = request == null || request.occurredAt() == null ? LocalDate.now() : request.occurredAt();
        Transaction original = transactions.findOwnedBy(transactionId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Transaction not found"));
        if (original.getReversalOf() != null) {
            throw new ConflictException(
                    "A reversal cannot be reversed; record a new transaction instead");
        }
        if (transactions.existsByReversalOf(transactionId)) {
            throw new ConflictException("Transaction was already reversed");
        }
        requireBucketUnchanged(user, original.getSourceBucketId(), original.getProviderAccountId());
        requireBucketUnchanged(user, original.getDestinationBucketId(), original.getDestinationAccountId());
        return createTransaction.execute(mirrorOf(user, device, original, occurredAt));
    }

    /**
     * A bucket archived or moved to another account since the original can never take
     * the mirror. Refused here with that reason, since the ledger's check says retry.
     */
    private void requireBucketUnchanged(AuthenticatedUser user, UUID bucketId, UUID accountId) {
        if (bucketId == null) {
            return;
        }
        Bucket bucket = buckets.findOwnedBy(bucketId, user.subject(), user.issuer())
                .orElseThrow(() -> new ConflictException("A bucket in this transaction no longer exists"));
        if (bucket.isArchived()) {
            throw new ConflictException("A bucket in this transaction is archived, so it can no longer be reversed");
        }
        if (!bucket.getAccountId().equals(accountId)) {
            throw new ConflictException(
                    "A bucket in this transaction has moved to another account, so it can no longer be reversed");
        }
    }

    private static Movement mirrorOf(AuthenticatedUser user, DeviceId device, Transaction original,
                                     LocalDate occurredAt) {
        return new Movement(null, user,
                leg(original.getDestinationAccountId(), original.getDestinationBucketId()),
                leg(original.getProviderAccountId(), original.getSourceBucketId()),
                original.getTransactionAmount(),
                original.getCategory(),
                occurredAt,
                "Reversal of " + original.getId(),
                original.getId(),
                null,
                device);
    }

    private static Leg leg(UUID accountId, UUID bucketId) {
        return accountId == null ? null : new Leg(accountId, bucketId);
    }
}
