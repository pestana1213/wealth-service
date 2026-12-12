package com.finance.wealth_service.exception;

import com.finance.wealth_service.observability.StaleRecord;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * An edit based on a version that another device has since replaced. Rendered as 409 with
 * {@link #current()} as the body instead of a problem detail, so the client can show both.
 */
public class StaleVersionException extends WealthException {
    private final StaleRecord record;
    private final transient Object current;

    public StaleVersionException(StaleRecord record, long sent, long now, Object current) {
        super(label(record) + " changed since version " + sent + "; it is now at version " + now);
        this.record = record;
        this.current = Objects.requireNonNull(current, "current is required");
    }

    /** A null {@code sent} skips the check, so clients that send no version still edit. */
    public static void check(StaleRecord record, Long sent, Long now, Supplier<Object> current) {
        if (sent != null && !sent.equals(now)) {
            throw new StaleVersionException(record, sent, now, current.get());
        }
    }

    public StaleRecord record() {
        return record;
    }

    public Object current() {
        return current;
    }

    private static String label(StaleRecord record) {
        String name = record.name();
        return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }
}
