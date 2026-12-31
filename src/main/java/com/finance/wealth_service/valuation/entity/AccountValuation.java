package com.finance.wealth_service.valuation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "account_valuations")
public class AccountValuation implements Persistable<UUID> {

    @Id
    private UUID id;

    // The client may choose the id and there is no @Version, so without this flag save() would
    // merge, overwriting an existing row with that id instead of failing on the primary key.
    @Transient
    private boolean isNew = true;

    @NotNull
    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @NotNull
    @PositiveOrZero
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal value;

    // The account balance on valuedAt, negative when overdrawn. Null on rows older than the column.
    @Column(name = "invested_money", precision = 19, scale = 2)
    private BigDecimal investedMoney;

    @NotNull
    @Column(name = "valued_at", nullable = false)
    private LocalDate valuedAt;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AccountValuation() {
    }

    public AccountValuation(UUID accountId, BigDecimal value, BigDecimal investedMoney, LocalDate valuedAt) {
        this(null, accountId, value, investedMoney, valuedAt);
    }

    /** {@code id} is the one the client chose, or null for a random one. */
    public AccountValuation(UUID id, UUID accountId, BigDecimal value, BigDecimal investedMoney, LocalDate valuedAt) {
        this.id = id == null ? UUID.randomUUID() : id;
        this.accountId = accountId;
        this.value = value.setScale(2, java.math.RoundingMode.UNNECESSARY);
        this.valuedAt = valuedAt;
        this.investedMoney = investedMoney;
        this.createdAt = Instant.now();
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

    public UUID getAccountId() {
        return accountId;
    }

    public BigDecimal getValue() {
        return value;
    }

    public LocalDate getValuedAt() {
        return valuedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public BigDecimal getInvestedMoney() {
        return investedMoney;
    }
}
