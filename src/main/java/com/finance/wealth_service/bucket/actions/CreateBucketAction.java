package com.finance.wealth_service.bucket.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.Created;
import com.finance.wealth_service.common.RepeatedCreate;
import java.util.UUID;
import java.util.Optional;

import com.finance.wealth_service.bucket.dto.CreateBucketRequest;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.account.port.AccountPort;
import com.finance.wealth_service.account.port.UserPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.finance.wealth_service.exception.NotFoundException;
import java.math.BigDecimal;

@Service
public class CreateBucketAction {
    private final BucketRepository buckets;
    private final UserPort users;
    private final AccountPort accounts;

    public CreateBucketAction(BucketRepository buckets, UserPort users, AccountPort accounts) {
        this.buckets = buckets;
        this.users = users;
        this.accounts = accounts;
    }

    @Transactional
    public Created<Bucket> execute(AuthenticatedUser user, CreateBucketRequest request) {
        UUID userId = users.requireUserId(user);
        String name = request.name().strip();
        BigDecimal amount = request.currentAmount() == null ? BigDecimal.ZERO : request.currentAmount();
        Optional<Bucket> repeat = RepeatedCreate.of(request.id(),
                () -> buckets.findOwnedBy(request.id(), user.subject(), user.issuer()),
                () -> buckets.existsById(request.id()),
                bucket -> bucket.getAccountId().equals(request.accountId())
                        && bucket.getName().equals(name)
                        && RepeatedCreate.sameAmount(amount, bucket.getCurrentAmount()),
                "Bucket");
        if (repeat.isPresent()) {
            return Created.repeated(repeat.get());
        }
        if (!accounts.isOwnedBy(request.accountId(), user.subject(), user.issuer())) {
            throw new NotFoundException("Account not found");
        }
        return Created.made(buckets.save(new Bucket(request.id(), userId, request.accountId(), name, amount)));
    }
}
