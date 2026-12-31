package com.finance.wealth_service.goal.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.goal.actions.CompleteGoalAction;
import com.finance.wealth_service.goal.dto.CompleteGoalRequest;
import com.finance.wealth_service.goal.dto.CreateGoalResponse;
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
@Tag(name = "Goals", description = "Target amounts for buckets")
public class CompleteGoal {
    private final CompleteGoalAction action;

    public CompleteGoal(CompleteGoalAction action) {
        this.action = action;
    }

    @PostMapping("/goals/{goalId}/completion")
    @Operation(summary = "Mark a goal as spent",
            description = "Completes the goal and, when expense is sent, records it from the goal's bucket. "
                    + "A repeat with the same date and expense id answers 200 and moves no money.")
    public ResponseEntity<CreateGoalResponse> complete(@AuthenticationPrincipal AuthenticatedUser user, DeviceId device,
                                                       @PathVariable UUID goalId,
                                                       @Valid @RequestBody CompleteGoalRequest request) {
        return action.execute(user, device, goalId, request).respond(CreateGoalResponse::from);
    }
}
