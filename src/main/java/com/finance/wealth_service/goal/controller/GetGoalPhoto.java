package com.finance.wealth_service.goal.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.goal.actions.GetGoalPhotoAction;
import com.finance.wealth_service.goal.dto.GoalPhotoDataResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(name = "Goals", description = "Target amounts for buckets")
public class GetGoalPhoto {
    private final GetGoalPhotoAction action;

    public GetGoalPhoto(GetGoalPhotoAction action) {
        this.action = action;
    }

    @GetMapping("/goals/{goalId}/photos/{photoId}")
    @Operation(summary = "Get a photo", description = "Returns the photo with its bytes in base64.")
    public GoalPhotoDataResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID goalId,
                                     @PathVariable UUID photoId) {
        return GoalPhotoDataResponse.from(action.execute(user, goalId, photoId));
    }
}
