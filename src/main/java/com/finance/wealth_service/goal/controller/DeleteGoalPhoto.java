package com.finance.wealth_service.goal.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.goal.actions.DeleteGoalPhotoAction;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(name = "Goals", description = "Target amounts for buckets")
public class DeleteGoalPhoto {
    private final DeleteGoalPhotoAction action;

    public DeleteGoalPhoto(DeleteGoalPhotoAction action) {
        this.action = action;
    }

    @DeleteMapping("/goals/{goalId}/photos/{photoId}")
    @Operation(summary = "Delete a photo", description = "Removes the photo and leaves its goal as it is.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID goalId,
                       @PathVariable UUID photoId) {
        action.execute(user, goalId, photoId);
    }
}
