package com.finance.wealth_service.transaction.dto;

import jakarta.validation.constraints.PastOrPresent;
import java.time.LocalDate;

/** The body is optional. {@code occurredAt} dates a reversal made offline; without it the date is today. */
public record ReverseTransactionRequest(@PastOrPresent LocalDate occurredAt) {

    public static final ReverseTransactionRequest EMPTY = new ReverseTransactionRequest(null);
}
