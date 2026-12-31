package com.finance.wealth_service.goal.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.goal.actions.ReopenGoalAction;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.PastOrPresent;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@Tag(name = "Goals", description = "Target amounts for buckets")
public class ReopenGoal {
    private final ReopenGoalAction action;

    public ReopenGoal(ReopenGoalAction action) {
        this.action = action;
    }

    @DeleteMapping("/goals/{goalId}/completion")
    @Operation(summary = "Reopen a goal",
            description = "Reverses the goal's expense, dated on or today, unless it was already reversed. "
                    + "An open goal is left as it is.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reopen(@AuthenticationPrincipal AuthenticatedUser user, DeviceId device, @PathVariable UUID goalId,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                       @PastOrPresent LocalDate on) {
        action.execute(user, device, goalId, on);
    }
}
