package com.finance.wealth_service.observability;

import java.util.Locale;

public enum StaleRecord {
    ACCOUNT, BUCKET, GOAL, RECURRING;

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
