package com.finance.wealth_service.exception;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * An edit was based on a version of the record that is no longer the current one:
 * another device changed it since. Rendered as 409 whose body is {@link #current()},
 * the record as it is now, not a problem detail, so the client can show both.
 */
public class StaleVersionException extends WealthException {
    private final String record;
    private final transient Object current;

    /**
     * @param what    the record's name, such as "Account", for the log message and the metric
     * @param sent    the version the request was based on
     * @param now     the record's current version
     * @param current the record as it is now, as its response DTO (with its version)
     */
    public StaleVersionException(String what, long sent, long now, Object current) {
        super(what + " changed since version " + sent + "; it is now at version " + now);
        this.record = what.toLowerCase(Locale.ROOT);
        this.current = Objects.requireNonNull(current, "current is required");
    }

    /** Throws when {@code sent} is given and is not {@code now}; without a version an edit goes through. */
    public static void check(String what, Long sent, Long now, Supplier<Object> current) {
        if (sent != null && !sent.equals(now)) {
            throw new StaleVersionException(what, sent, now, current.get());
        }
    }

    /** The kind of record, in lower case: account, bucket, goal or recurring. */
    public String record() {
        return record;
    }

    public Object current() {
        return current;
    }
}
