package com.finance.wealth_service.goal.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Jackson calls a setter only for keys in the body, explicit nulls included, so
 * {@code goalObjectiveSent} tells an omitted date from one sent as null. A record cannot.
 */
public class UpdateGoalRequest {
    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal goalAmount;

    private LocalDate goalObjective;
    private boolean goalObjectiveSent;

    private Long version;

    public void setGoalAmount(BigDecimal goalAmount) {
        this.goalAmount = goalAmount;
    }

    public void setGoalObjective(LocalDate goalObjective) {
        this.goalObjective = goalObjective;
        this.goalObjectiveSent = true;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public BigDecimal goalAmount() {
        return goalAmount;
    }

    public boolean goalObjectiveSent() {
        return goalObjectiveSent;
    }

    public LocalDate goalObjective() {
        return goalObjective;
    }

    /** Null applies the edit whatever the goal's version. */
    public Long version() {
        return version;
    }
}
