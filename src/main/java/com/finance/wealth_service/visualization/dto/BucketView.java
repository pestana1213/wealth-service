package com.finance.wealth_service.visualization.dto;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** @param goals open ones, soonest objective first; every goal reads the bucket's one balance */
public record BucketView(UUID id, String name, BigDecimal currentAmount, List<GoalView> goals, Long version) {}