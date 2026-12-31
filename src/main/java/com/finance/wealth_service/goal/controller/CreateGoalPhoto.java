package com.finance.wealth_service.goal.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.goal.actions.CreateGoalPhotoAction;
import com.finance.wealth_service.goal.dto.CreateGoalPhotoRequest;
import com.finance.wealth_service.goal.dto.GoalPhotoResponse;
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
public class CreateGoalPhoto {
    private final CreateGoalPhotoAction action;

    public CreateGoalPhoto(CreateGoalPhotoAction action) {
        this.action = action;
    }

    @PostMapping("/goals/{goalId}/photos")
    @Operation(summary = "Add a photo to a goal",
            description = "Takes a base64 JPEG of up to 1 MiB, ten per goal. "
                    + "A repeat with the same id and bytes answers 200 with the first photo.")
    public ResponseEntity<GoalPhotoResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
                                                    @PathVariable UUID goalId,
                                                    @Valid @RequestBody CreateGoalPhotoRequest request) {
        return action.execute(user, goalId, request).respond(GoalPhotoResponse::from);
    }
}
