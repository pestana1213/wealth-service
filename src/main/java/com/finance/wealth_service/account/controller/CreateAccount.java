package com.finance.wealth_service.account.controller;

import com.finance.wealth_service.account.actions.CreateAccountAction;
import com.finance.wealth_service.account.dto.CreateAccountRequest;
import com.finance.wealth_service.account.dto.CreateAccountResponse;
import com.finance.wealth_service.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "Accounts", description = "Financial accounts")
public class CreateAccount {
    private final CreateAccountAction action;

    public CreateAccount(CreateAccountAction action) {
        this.action = action;
    }

    @PostMapping("/accounts")
    @Operation(summary = "Create an account", description = "Creates an account with an optional initial balance. A repeat with the same id and content answers 200 with the record made the first time.")
    public ResponseEntity<CreateAccountResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
                                        @Valid @RequestBody CreateAccountRequest request) {
        return action.execute(user, request).respond(CreateAccountResponse::from);
    }

}
