package com.finance.wealth_service.observability;

import java.util.Locale;

public enum AutoRunResult {
    OK, ERROR;

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
