package com.finance.wealth_service.transaction.dto;

import jakarta.validation.constraints.PastOrPresent;
import java.time.LocalDate;

/**
 * Optional, as is the body. {@code occurredAt} dates the reversal, as when it was made
 * on a device that was offline; without it the reversal is dated today.
 */
public record ReverseTransactionRequest(@PastOrPresent LocalDate occurredAt) {

    public static final ReverseTransactionRequest EMPTY = new ReverseTransactionRequest(null);
}
