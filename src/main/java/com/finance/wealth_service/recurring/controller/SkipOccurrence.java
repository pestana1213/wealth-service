package com.finance.wealth_service.recurring.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.recurring.actions.SkipOccurrenceAction;
import com.finance.wealth_service.recurring.dto.SkipOccurrenceRequest;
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
public class SkipOccurrence {

    private final SkipOccurrenceAction action;

    public SkipOccurrence(SkipOccurrenceAction action) {
        this.action = action;
    }

    @PostMapping("/v1/recurring/{recurringId}/skip")
    @Operation(summary = "Skip the next occurrence",
            description = "Marks the recurring's next due occurrence as skipped, recording no transaction, and moves the "
                    + "schedule on: 204. With occurrenceOn, skips that occurrence, which must be the next due one; one "
                    + "already skipped answers 200, one already confirmed answers 409.")
    public ResponseEntity<Void> skip(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID recurringId,
                                     @Valid @RequestBody(required = false) SkipOccurrenceRequest request) {
        boolean isNew = action.execute(user, recurringId, request).isNew();
        return isNew ? ResponseEntity.noContent().build() : ResponseEntity.ok().build();
    }
}
