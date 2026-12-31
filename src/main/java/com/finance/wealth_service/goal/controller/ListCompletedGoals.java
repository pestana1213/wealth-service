package com.finance.wealth_service.goal.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.goal.actions.ListCompletedGoalsAction;
import com.finance.wealth_service.goal.dto.CompletedGoalResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Goals", description = "Target amounts for buckets")
public class ListCompletedGoals {
    private final ListCompletedGoalsAction action;

    public ListCompletedGoals(ListCompletedGoalsAction action) {
        this.action = action;
    }

    @GetMapping("/goals/completed")
    @Operation(summary = "List completed goals",
            description = "Latest first, archived buckets included, with the ids of each goal's photos.")
    public List<CompletedGoalResponse> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return action.execute(user);
    }
}
