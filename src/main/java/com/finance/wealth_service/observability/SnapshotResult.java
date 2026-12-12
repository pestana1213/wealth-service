package com.finance.wealth_service.observability;

import java.util.Locale;

public enum SnapshotResult {
    OK, NOT_FOUND, ERROR;

    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
