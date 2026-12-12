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
     * Null when the header is missing or not a 36-character UUID. The device is only
     * recorded in the history, so a bad value never fails the request.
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
