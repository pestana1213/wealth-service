package com.finance.wealth_service.recurring.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.recurring.actions.ConfirmOccurrenceAction;
import com.finance.wealth_service.recurring.dto.ConfirmOccurrenceRequest;
import com.finance.wealth_service.transaction.dto.CreateTransactionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(name = "Recurring", description = "Recurring movements")
public class ConfirmOccurrence {

    private final ConfirmOccurrenceAction action;

    public ConfirmOccurrence(ConfirmOccurrenceAction action) {
        this.action = action;
    }

    @PostMapping("/v1/recurring/{recurringId}/confirm")
    @Operation(summary = "Confirm the next occurrence",
            description = "Records the next due occurrence, or the one in occurrenceOn, as a transaction. "
                    + "A repeat with the same occurrenceOn answers 200 with the earlier transaction, and a skipped "
                    + "occurrence answers 409.")
    public ResponseEntity<CreateTransactionResponse> confirm(@AuthenticationPrincipal AuthenticatedUser user, DeviceId device,
                                             @PathVariable UUID recurringId,
                                             @Valid @RequestBody(required = false) ConfirmOccurrenceRequest request) {
        return action.execute(user, device, recurringId, request).respond(CreateTransactionResponse::from);
    }
}
