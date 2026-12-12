package com.finance.wealth_service.recurring.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Every field is optional, and the body itself may be omitted. Without
 * {@code transactionAmount} the recurring's amount is used; without {@code occurredAt}
 * the transaction is dated on the occurrence day. {@code occurrenceOn} names the
 * occurrence, so a confirm sent again lands once; without it the oldest due
 * occurrence is confirmed.
 */
public record ConfirmOccurrenceRequest(
        @Positive @Digits(integer = 17, fraction = 2) BigDecimal transactionAmount,
        @PastOrPresent LocalDate occurredAt,
        @PastOrPresent LocalDate occurrenceOn) {

    public static final ConfirmOccurrenceRequest EMPTY = new ConfirmOccurrenceRequest(null, null, null);
}
