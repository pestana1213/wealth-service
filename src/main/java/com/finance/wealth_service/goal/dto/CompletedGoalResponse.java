package com.finance.wealth_service.goal.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code spentAmount} is null when no expense was recorded or it was reversed. {@code photos} holds ids only. */
public record CompletedGoalResponse(UUID id, UUID bucketId, String bucketName, boolean bucketArchived,
                                    BigDecimal goalAmount, LocalDate goalObjective, LocalDate completedOn,
                                    BigDecimal spentAmount, List<UUID> photos, Long version) {
    public static CompletedGoalResponse from(CompletedGoalRow goal, List<UUID> photos) {
        return new CompletedGoalResponse(goal.id(), goal.bucketId(), goal.bucketName(), goal.bucketArchived(),
                goal.goalAmount(), goal.goalObjective(), goal.completedOn(), goal.spentAmount(), photos,
                goal.version());
    }
}
