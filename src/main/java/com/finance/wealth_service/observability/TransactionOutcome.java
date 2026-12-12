package com.finance.wealth_service.observability;

import java.util.Locale;

public enum TransactionOutcome {
    CREATED, INVALID, CONFLICT;

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
