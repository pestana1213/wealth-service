package com.finance.wealth_service.account.dto;

import com.finance.wealth_service.account.AccountType;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Null fields keep their value. The path names the account. */
public record UpdateAccountRequest(
        @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") @Size(max = 255) String name,
        AccountType type,
        Long version) {}
