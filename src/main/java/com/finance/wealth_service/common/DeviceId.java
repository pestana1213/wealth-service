package com.finance.wealth_service.common;

import java.util.Objects;
import java.util.UUID;

/** The device that sent a request, as it names itself in the {@value #HEADER} header. */
public record DeviceId(UUID value) {

    public static final String HEADER = "X-Device-Id";

    public DeviceId {
        Objects.requireNonNull(value, "value is required");
    }

    /**
     * The device a header names, or null when it is missing or not a UUID in its
     * usual 36-character form. Which device sent a request is only for the
     * history, so a bad value never fails the request.
     */
    public static DeviceId fromHeader(String header) {
        if (header == null || header.length() != 36) {
            return null;
        }
        try {
            return new DeviceId(UUID.fromString(header));
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }
}
