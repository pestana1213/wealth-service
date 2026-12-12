package com.finance.wealth_service.visualization.dto;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
/**
 * currentAmount is the money contributed. marketValue and investedMoney come from the latest
 * valuation and are null when the account has none.
 */
public record AccountView(UUID id, String name, BigDecimal currentAmount,
                          BigDecimal allocatedAmount,
                          BigDecimal availableAmount,
                          BigDecimal marketValue, BigDecimal investedMoney,
                          List<BucketView> buckets, Long version) {}
