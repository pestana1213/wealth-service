package com.finance.wealth_service.goal.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A completed goal as the query reads it, before its photos are added. */
public record CompletedGoalRow(UUID id, UUID bucketId, String bucketName, boolean bucketArchived,
                               BigDecimal goalAmount, LocalDate goalObjective, LocalDate completedOn,
                               BigDecimal spentAmount, Long version) {}
