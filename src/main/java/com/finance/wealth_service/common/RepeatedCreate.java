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
 * The check every create runs when the client names the id of the record. The app
 * sends a create again when it cannot tell whether the first send arrived, so a
 * repeat must land once:
 * <ul>
 *   <li>no id, or an id nothing has yet: empty, and the caller creates the record;</li>
 *   <li>the caller's record with the same content: that record, answered with 200;</li>
 *   <li>the caller's record with other content: 409;</li>
 *   <li>another user's record: 404, as if it did not exist, so ids reveal nothing.</li>
 * </ul>
 * Content is compared with the record as it is now. Two requests racing with the same
 * new id both find nothing; the second insert then fails on the primary key, which
 * answers 409, and the client's next resend gets the 200.
 */
public final class RepeatedCreate {

    private RepeatedCreate() {
    }

    /**
     * @param ownedByCaller the record with {@code id}, if it is the caller's
     * @param existsAtAll   whether any user has a record with {@code id}
     * @param what          the record's name for the problem detail, such as "Account"
     */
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
     * Whether a stored side of a movement is the side a request named. A request names
     * an account or a bucket; a stored side keeps the bucket's account too, so a bucket
     * is compared by itself.
     */
    public static boolean sameSide(UUID requestedAccount, UUID requestedBucket,
                                   UUID storedAccount, UUID storedBucket) {
        if (requestedBucket != null) {
            return requestedAccount == null && requestedBucket.equals(storedBucket);
        }
        return Objects.equals(requestedAccount, storedAccount) && storedBucket == null;
    }

    /** Amounts compared by value, so 10.0 and 10.00 are the same. */
    public static boolean sameAmount(BigDecimal requested, BigDecimal stored) {
        return requested == null ? stored == null : stored != null && requested.compareTo(stored) == 0;
    }
}
