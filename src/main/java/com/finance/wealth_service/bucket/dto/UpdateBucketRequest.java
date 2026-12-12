package com.finance.wealth_service.bucket.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Null fields stay unchanged. A {@code currentAmount} correction records no transaction
 * and leaves account balances unchanged.
 */
public record UpdateBucketRequest(
        UUID accountId,
        @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") @Size(max = 255) String name,
        @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal currentAmount,
        Long version) {}
