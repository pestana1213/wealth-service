package com.finance.wealth_service.goal.dto;

import com.finance.wealth_service.goal.entity.GoalPhoto;

import java.time.Instant;
import java.util.UUID;

/** A photo without its bytes. */
public record GoalPhotoResponse(UUID id, UUID goalId, Instant createdAt) {
    public static GoalPhotoResponse from(GoalPhoto photo) {
        return new GoalPhotoResponse(photo.getId(), photo.getGoalId(), photo.getCreatedAt());
    }
}
