package com.finance.wealth_service.recurring.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * {@code occurrenceOn} makes a repeated confirm take effect once. Without it, the oldest due occurrence
 * is confirmed.
 */
public record ConfirmOccurrenceRequest(
        @Positive @Digits(integer = 17, fraction = 2) BigDecimal transactionAmount,
        @PastOrPresent LocalDate occurredAt,
        @PastOrPresent LocalDate occurrenceOn) {

    public static final ConfirmOccurrenceRequest EMPTY = new ConfirmOccurrenceRequest(null, null, null);
}
