package com.finance.wealth_service.goal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "goal_photos")
public class GoalPhoto implements Persistable<UUID> {

    @Id
    private UUID id;

    // The client may choose the id and there is no @Version, so without this flag save()
    // merges, overwriting an existing row instead of failing on the primary key.
    @Transient
    private boolean isNew = true;

    @Column(name = "goal_id", nullable = false, updatable = false)
    private UUID goalId;

    @Column(nullable = false, updatable = false)
    private byte[] data;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected GoalPhoto() {
    }

    public GoalPhoto(UUID id, UUID goalId, byte[] data) {
        this.id = id == null ? UUID.randomUUID() : id;
        this.goalId = Objects.requireNonNull(goalId, "goalId is required");
        this.data = Objects.requireNonNull(data, "data is required");
        // Postgres keeps microseconds, so a repeat answers the same instant as the first create.
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markStored() {
        this.isNew = false;
    }

    public UUID getGoalId() {
        return goalId;
    }

    public byte[] getData() {
        return data;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
