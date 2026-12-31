package com.finance.wealth_service.goal.dto;

import com.finance.wealth_service.transaction.entity.TransactionCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Without {@code expense} no money moves: the spending was already recorded. */
public record CompleteGoalRequest(@NotNull @PastOrPresent LocalDate completedOn, @Valid Expense expense) {

    /** A null {@code description} becomes the bucket's name. */
    public record Expense(
            UUID id,
            @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
            @NotNull TransactionCategory category,
            @Size(max = 255) String description) {}
}
