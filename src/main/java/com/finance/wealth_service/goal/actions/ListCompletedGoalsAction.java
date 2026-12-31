package com.finance.wealth_service.goal.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.account.port.UserPort;
import com.finance.wealth_service.goal.dto.CompletedGoalResponse;
import com.finance.wealth_service.goal.dto.GoalPhotoResponse;
import com.finance.wealth_service.goal.repository.GoalPhotoRepository;
import com.finance.wealth_service.goal.repository.GoalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ListCompletedGoalsAction {
    private final UserPort users;
    private final GoalRepository goals;
    private final GoalPhotoRepository photos;

    public ListCompletedGoalsAction(UserPort users, GoalRepository goals, GoalPhotoRepository photos) {
        this.users = users;
        this.goals = goals;
        this.photos = photos;
    }

    @Transactional(readOnly = true)
    public List<CompletedGoalResponse> execute(AuthenticatedUser user) {
        UUID userId = users.requireUserId(user);
        Map<UUID, List<UUID>> photosByGoal = photos.findAllForSnapshot(userId).stream()
                .collect(Collectors.groupingBy(GoalPhotoResponse::goalId,
                        Collectors.mapping(GoalPhotoResponse::id, Collectors.toList())));
        return goals.findCompleted(userId).stream()
                .map(goal -> CompletedGoalResponse.from(goal, photosByGoal.getOrDefault(goal.id(), List.of())))
                .toList();
    }
}
