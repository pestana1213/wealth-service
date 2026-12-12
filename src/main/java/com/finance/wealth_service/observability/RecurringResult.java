package com.finance.wealth_service.observability;

import java.util.Locale;

public enum RecurringResult {
    CREATED, UPDATED, DELETED, CONFIRMED, SKIPPED, REPEATED, RECORDED, REFUSED, CONFLICT, STALE,
    NOT_FOUND, INVALID, REJECTED, FAILED;

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
