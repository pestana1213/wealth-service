package com.finance.wealth_service.recurring.dto;

import jakarta.validation.constraints.PastOrPresent;
import java.time.LocalDate;

/**
 * Optional, as is the body. {@code occurrenceOn} names the occurrence, so a skip sent
 * again lands once; without it the oldest due occurrence is skipped.
 */
public record SkipOccurrenceRequest(@PastOrPresent LocalDate occurrenceOn) {

    public static final SkipOccurrenceRequest EMPTY = new SkipOccurrenceRequest(null);
}
