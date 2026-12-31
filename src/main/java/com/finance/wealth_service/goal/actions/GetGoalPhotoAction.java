package com.finance.wealth_service.goal.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.goal.entity.GoalPhoto;
import com.finance.wealth_service.goal.repository.GoalPhotoRepository;
import com.finance.wealth_service.goal.repository.GoalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class GetGoalPhotoAction {
    private final GoalRepository goals;
    private final GoalPhotoRepository photos;

    public GetGoalPhotoAction(GoalRepository goals, GoalPhotoRepository photos) {
        this.goals = goals;
        this.photos = photos;
    }

    @Transactional(readOnly = true)
    public GoalPhoto execute(AuthenticatedUser user, UUID goalId, UUID photoId) {
        goals.findOwnedBy(goalId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Goal not found"));
        return photos.findByIdAndGoalId(photoId, goalId)
                .orElseThrow(() -> new NotFoundException("Photo not found"));
    }
}
