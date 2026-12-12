package com.finance.wealth_service.bucket.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;

import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class ArchiveBucketAction {
    private final BucketRepository buckets;

    public ArchiveBucketAction(BucketRepository buckets) {
        this.buckets = buckets;
    }

    /**
     * Keeps the row so the transaction history still names the bucket. A non-zero balance
     * would drop out of the allocated total, so the money must move out first.
     */
    @Transactional
    public void execute(AuthenticatedUser user, UUID bucketId) {
        Bucket bucket = buckets.findOwnedBy(bucketId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Bucket not found"));
        if (bucket.getCurrentAmount().compareTo(BigDecimal.ZERO) != 0) {
            throw new ConflictException(
                    "Bucket still holds money; move the allocation out before archiving it");
        }
        bucket.archive();
        buckets.saveAndFlush(bucket);
    }
}
