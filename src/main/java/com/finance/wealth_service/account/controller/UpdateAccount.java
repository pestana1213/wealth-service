package com.finance.wealth_service.account.controller;

import com.finance.wealth_service.account.actions.UpdateAccountAction;
import com.finance.wealth_service.account.dto.CreateAccountResponse;
import com.finance.wealth_service.account.dto.UpdateAccountRequest;
import com.finance.wealth_service.auth.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(name = "Accounts", description = "Financial accounts")
public class UpdateAccount {
    private final UpdateAccountAction action;

    public UpdateAccount(UpdateAccountAction action) {
        this.action = action;
    }

    @PatchMapping("/accounts/{accountId}")
    @Operation(summary = "Update an account",
            description = "Updates the account name and/or type. Omitted fields are left unchanged. Balance changes go through transactions."
                    + " With version, the edit applies only to that version of the record; otherwise 409 with the record as it is now.")
    public CreateAccountResponse updateAccount(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID accountId,
                                               @Valid @RequestBody UpdateAccountRequest request) {
        return CreateAccountResponse.from(action.execute(user, accountId, request));
    }
}
