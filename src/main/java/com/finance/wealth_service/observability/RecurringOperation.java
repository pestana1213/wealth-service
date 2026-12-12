package com.finance.wealth_service.observability;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

import static com.finance.wealth_service.observability.RecurringResult.CONFIRMED;
import static com.finance.wealth_service.observability.RecurringResult.CONFLICT;
import static com.finance.wealth_service.observability.RecurringResult.CREATED;
import static com.finance.wealth_service.observability.RecurringResult.DELETED;
import static com.finance.wealth_service.observability.RecurringResult.FAILED;
import static com.finance.wealth_service.observability.RecurringResult.INVALID;
import static com.finance.wealth_service.observability.RecurringResult.NOT_FOUND;
import static com.finance.wealth_service.observability.RecurringResult.RECORDED;
import static com.finance.wealth_service.observability.RecurringResult.REFUSED;
import static com.finance.wealth_service.observability.RecurringResult.REJECTED;
import static com.finance.wealth_service.observability.RecurringResult.REPEATED;
import static com.finance.wealth_service.observability.RecurringResult.SKIPPED;
import static com.finance.wealth_service.observability.RecurringResult.STALE;
import static com.finance.wealth_service.observability.RecurringResult.UPDATED;

public enum RecurringOperation {
    CREATE(EnumSet.of(CREATED, NOT_FOUND)),
    UPDATE(EnumSet.of(UPDATED, CONFLICT, STALE, NOT_FOUND, INVALID)),
    DELETE(EnumSet.of(DELETED, CONFLICT, NOT_FOUND)),
    CONFIRM(EnumSet.of(CONFIRMED, REPEATED, CONFLICT, NOT_FOUND, REJECTED)),
    SKIP(EnumSet.of(SKIPPED, REPEATED, CONFLICT, NOT_FOUND, REJECTED)),
    AUTO(EnumSet.of(RECORDED, REFUSED, CONFLICT, FAILED));

    private final Set<RecurringResult> results;

    RecurringOperation(Set<RecurringResult> results) {
        this.results = Collections.unmodifiableSet(results);
    }

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The results this operation records; any other result is a programming error. */
    public Set<RecurringResult> results() {
        return results;
    }
}
