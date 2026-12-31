package com.finance.wealth_service.goal.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.goal.repository.GoalPhotoRepository;
import com.finance.wealth_service.goal.repository.GoalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class DeleteGoalPhotoAction {
    private final GoalRepository goals;
    private final GoalPhotoRepository photos;

    public DeleteGoalPhotoAction(GoalRepository goals, GoalPhotoRepository photos) {
        this.goals = goals;
        this.photos = photos;
    }

    @Transactional
    public void execute(AuthenticatedUser user, UUID goalId, UUID photoId) {
        goals.findOwnedBy(goalId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Goal not found"));
        if (photos.deletePhoto(photoId, goalId) == 0) {
            throw new NotFoundException("Photo not found");
        }
    }
}
