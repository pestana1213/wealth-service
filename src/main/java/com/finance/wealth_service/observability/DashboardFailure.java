package com.finance.wealth_service.observability;

import java.util.Locale;

public enum DashboardFailure {
    NOT_FOUND, ERROR;

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
