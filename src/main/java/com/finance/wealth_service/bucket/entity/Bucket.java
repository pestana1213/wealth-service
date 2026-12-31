package com.finance.wealth_service.bucket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import java.math.BigDecimal;
import java.util.Objects;

@Entity
@Table(name = "buckets")
public class Bucket {

    @Id
    private UUID id;

    @Version
    @Column(nullable = false)
    private Long version;

    @NotNull
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @NotNull
    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @NotBlank
    @Column(nullable = false)
    private String name;

    @NotNull
    @PositiveOrZero
    @Column(name = "current_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal currentAmount = new BigDecimal("0.00");

    @Column(nullable = false)
    private boolean archived = false;

    protected Bucket() {
    }

    public Bucket(UUID userId, UUID accountId, String name) {
        this(userId, accountId, name, BigDecimal.ZERO);
    }

    public Bucket(UUID userId, UUID accountId, String name, BigDecimal currentAmount) {
        this(null, userId, accountId, name, currentAmount);
    }

    public Bucket(UUID id, UUID userId, UUID accountId, String name, BigDecimal currentAmount) {
        this.id = id == null ? UUID.randomUUID() : id;
        this.userId = userId;
        this.accountId = Objects.requireNonNull(accountId, "accountId is required");
        this.name = name;
        setCurrentAmount(currentAmount);
    }

    public UUID getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getCurrentAmount() {
        return currentAmount;
    }

    public boolean isArchived() {
        return archived;
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name is required");
    }

    public void moveTo(UUID accountId) {
        this.accountId = Objects.requireNonNull(accountId, "accountId is required");
    }

    public void archive() {
        this.archived = true;
    }

    public void setCurrentAmount(BigDecimal currentAmount) {
        this.currentAmount = Objects.requireNonNull(currentAmount, "currentAmount is required")
                .setScale(2, java.math.RoundingMode.UNNECESSARY);
    }
}
