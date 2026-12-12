package com.finance.wealth_service.goal.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;

import com.finance.wealth_service.goal.dto.CreateGoalResponse;
import com.finance.wealth_service.goal.dto.UpdateGoalRequest;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.goal.repository.GoalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.exception.StaleVersionException;
import com.finance.wealth_service.observability.StaleRecord;

import java.util.UUID;

@Service
public class UpdateGoalAction {
    private final GoalRepository goals;

    public UpdateGoalAction(GoalRepository goals) {
        this.goals = goals;
    }

    @Transactional
    public Goal execute(AuthenticatedUser user, UUID goalId, UpdateGoalRequest request) {
        Goal goal = goals.findOwnedBy(goalId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Goal not found"));
        StaleVersionException.check(StaleRecord.GOAL, request.version(), goal.getVersion(),
                () -> CreateGoalResponse.from(goal));
        if (request.goalAmount() != null) {
            goal.setGoalAmount(request.goalAmount());
        }
        if (request.goalObjectiveSent()) {
            goal.setGoalObjective(request.goalObjective());
        }
        return goals.saveAndFlush(goal);
    }
}
