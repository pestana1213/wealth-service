package com.finance.wealth_service.recurring.dto;

import jakarta.validation.constraints.PastOrPresent;
import java.time.LocalDate;

/**
 * {@code occurrenceOn} makes a repeated skip take effect once. Without it, the oldest due occurrence is
 * skipped.
 */
public record SkipOccurrenceRequest(@PastOrPresent LocalDate occurrenceOn) {

    public static final SkipOccurrenceRequest EMPTY = new SkipOccurrenceRequest(null);
}
