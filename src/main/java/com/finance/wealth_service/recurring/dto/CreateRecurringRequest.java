package com.finance.wealth_service.recurring.dto;

import com.finance.wealth_service.recurring.entity.RecurringFrequency;
import com.finance.wealth_service.recurring.entity.RecurringMode;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * No origin is an income, no destination is an expense, both is a transfer. The action checks the WEEKLY
 * day range and {@code endsOn >= startsOn}, because an update must check them against stored values too.
 */
public record CreateRecurringRequest(
        UUID id,
        @NotBlank @Size(max = 255) String name,
        UUID fromAccountId,
        UUID fromBucketId,
        UUID toAccountId,
        UUID toBucketId,
        @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal transactionAmount,
        @NotNull TransactionCategory category,
        @NotNull RecurringFrequency frequency,
        @NotNull @Min(1) @Max(31) Integer day,
        @NotNull LocalDate startsOn,
        LocalDate endsOn,
        @NotNull RecurringMode mode) {}
