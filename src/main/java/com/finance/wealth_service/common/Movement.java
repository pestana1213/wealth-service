package com.finance.wealth_service.common;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import com.finance.wealth_service.transaction.entity.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A movement ready to post. Only a reversal sets {@code reversalOf} and only a recurring confirm sets
 * {@code occurrence}, so a client posting to {@code /transactions} cannot forge them. A null {@code id} gets a new one.
 */
public record Movement(UUID id, AuthenticatedUser owner, Leg from, Leg to, BigDecimal amount,
                       TransactionCategory category, LocalDate occurredAt,
                       String description, UUID reversalOf, Occurrence occurrence, DeviceId device) {

    public TransactionType type() {
        if (from == null) return TransactionType.INCOME;
        if (to == null)   return TransactionType.EXPENSE;
        return TransactionType.TRANSFER;
    }
}
