package com.finance.wealth_service.recurring.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.common.Leg;
import com.finance.wealth_service.common.Movement;
import com.finance.wealth_service.common.Occurrence;
import com.finance.wealth_service.recurring.entity.Recurring;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** The movement for one occurrence, used by confirm and by the AUTO job. */
final class OccurrenceMovement {

    private OccurrenceMovement() {
    }

    static Movement of(Recurring recurring, AuthenticatedUser owner, LocalDate occurrence,
                       BigDecimal amount, LocalDate occurredAt, DeviceId device) {
        return new Movement(null, owner,
                leg(recurring.getProviderAccountId(), recurring.getSourceBucketId()),
                leg(recurring.getDestinationAccountId(), recurring.getDestinationBucketId()),
                amount, recurring.getCategory(), occurredAt, recurring.getName(), null,
                new Occurrence(recurring.getId(), occurrence), device);
    }

    private static Leg leg(UUID accountId, UUID bucketId) {
        return accountId == null ? null : new Leg(accountId, bucketId);
    }
}
