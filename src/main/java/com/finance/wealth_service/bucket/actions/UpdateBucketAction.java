package com.finance.wealth_service.bucket.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;

import com.finance.wealth_service.account.port.AccountPort;
import com.finance.wealth_service.bucket.dto.CreateBucketResponse;
import com.finance.wealth_service.bucket.dto.UpdateBucketRequest;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.exception.StaleVersionException;
import com.finance.wealth_service.observability.StaleRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class UpdateBucketAction {
    private final BucketRepository buckets;
    private final AccountPort accounts;

    public UpdateBucketAction(BucketRepository buckets, AccountPort accounts) {
        this.buckets = buckets;
        this.accounts = accounts;
    }

    @Transactional
    public Bucket execute(AuthenticatedUser user, UUID bucketId, UpdateBucketRequest request) {
        Bucket bucket = buckets.findOwnedBy(bucketId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Bucket not found"));
        StaleVersionException.check(StaleRecord.BUCKET, request.version(), bucket.getVersion(),
                () -> CreateBucketResponse.from(bucket));
        if (bucket.isArchived()) {
            throw new ConflictException("Bucket is archived");
        }
        if (request.accountId() != null && !request.accountId().equals(bucket.getAccountId())) {
            moveToAccount(user, bucket, request.accountId());
        }
        if (request.name() != null) {
            bucket.setName(request.name().strip());
        }
        if (request.currentAmount() != null) {
            bucket.setCurrentAmount(request.currentAmount());
        }
        return buckets.saveAndFlush(bucket);
    }

    /**
     * The bucket's amount is a share of its account's balance. Moving a non-empty bucket
     * would under-allocate the old account and over-allocate the new one.
     */
    private void moveToAccount(AuthenticatedUser user, Bucket bucket, UUID accountId) {
        if (!accounts.isOwnedBy(accountId, user.subject(), user.issuer())) {
            throw new NotFoundException("Account not found");
        }
        if (bucket.getCurrentAmount().compareTo(BigDecimal.ZERO) != 0) {
            throw new ConflictException(
                    "Bucket still holds money; move the allocation out before changing its account");
        }
        bucket.moveTo(accountId);
    }
}
