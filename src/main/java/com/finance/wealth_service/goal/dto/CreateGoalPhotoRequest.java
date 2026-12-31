package com.finance.wealth_service.goal.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** {@code data} is a JPEG, base64 in JSON. */
public record CreateGoalPhotoRequest(UUID id, @NotNull byte[] data) {}
