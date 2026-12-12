package com.finance.wealth_service.observability;

import java.util.Locale;

public enum DashboardResult {
    OK, NOT_FOUND, ERROR;

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
