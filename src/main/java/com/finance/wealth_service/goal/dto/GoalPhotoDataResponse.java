package com.finance.wealth_service.goal.dto;

import com.finance.wealth_service.goal.entity.GoalPhoto;

import java.time.Instant;
import java.util.UUID;

/** {@code data} is a JPEG, base64 in JSON. */
public record GoalPhotoDataResponse(UUID id, UUID goalId, Instant createdAt, byte[] data) {
    public static GoalPhotoDataResponse from(GoalPhoto photo) {
        return new GoalPhotoDataResponse(photo.getId(), photo.getGoalId(), photo.getCreatedAt(), photo.getData());
    }
}
