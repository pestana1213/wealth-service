package com.finance.wealth_service.common;

import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Checks a create that names its own id, so a resent create lands once. Another user's id answers 404,
 * as if it did not exist. Two racing requests with the same new id both pass this check; the second
 * insert then fails on the primary key with 409.
 */
public final class RepeatedCreate {

    private RepeatedCreate() {
    }

    /** {@code what} names the record in the problem detail, such as "Account". */
    public static <T> Optional<T> of(UUID id, Supplier<Optional<T>> ownedByCaller, BooleanSupplier existsAtAll,
                                     Predicate<T> sameContent, String what) {
        if (id == null) {
            return Optional.empty();
        }
        Optional<T> own = ownedByCaller.get();
        if (own.isPresent()) {
            if (!sameContent.test(own.get())) {
                throw new ConflictException(what + " " + id + " already exists with different content");
            }
            return own;
        }
        if (existsAtAll.getAsBoolean()) {
            throw new NotFoundException(what + " not found");
        }
        return Optional.empty();
    }

    /**
     * A request names an account or a bucket, but a stored side keeps the bucket's account too,
     * so a bucket is compared alone.
     */
    public static boolean sameSide(UUID requestedAccount, UUID requestedBucket,
                                   UUID storedAccount, UUID storedBucket) {
        if (requestedBucket != null) {
            return requestedAccount == null && requestedBucket.equals(storedBucket);
        }
        return Objects.equals(requestedAccount, storedAccount) && storedBucket == null;
    }

    /** Compares by value, so 10.0 equals 10.00. */
    public static boolean sameAmount(BigDecimal requested, BigDecimal stored) {
        return requested == null ? stored == null : stored != null && requested.compareTo(stored) == 0;
    }
}
