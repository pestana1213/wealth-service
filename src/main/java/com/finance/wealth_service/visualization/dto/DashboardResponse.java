package com.finance.wealth_service.visualization.dto;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
/**
 * totalAmount is the money contributed. marketAmount counts each account at its latest valuation
 * plus money moved since, or at its balance without one. marketGain covers valued accounts only.
 */
public record DashboardResponse(UUID userId, BigDecimal totalAmount, BigDecimal allocatedAmount,
                                BigDecimal availableAmount, BigDecimal marketAmount, BigDecimal marketGain,
                                List<AccountView> accounts) {}