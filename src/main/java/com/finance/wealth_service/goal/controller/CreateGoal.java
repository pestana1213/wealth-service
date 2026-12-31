package com.finance.wealth_service.goal.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import com.finance.wealth_service.goal.actions.CreateGoalAction;
import com.finance.wealth_service.goal.dto.CreateGoalRequest;
import com.finance.wealth_service.goal.dto.CreateGoalResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "Goals", description = "Target amounts for buckets")
public class CreateGoal {
  private final CreateGoalAction action;

  public CreateGoal(CreateGoalAction action) {
    this.action = action;
  }

  @PostMapping("/goals")
  @Operation(summary = "Create a goal", description = "Creates a goal on an active bucket, and a repeat with the same id and content answers 200 with the goal made the first time.")
  public ResponseEntity<CreateGoalResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
      @Valid @RequestBody CreateGoalRequest request) {
    return action.execute(user, request).respond(CreateGoalResponse::from);
  }
}
