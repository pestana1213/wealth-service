package com.finance.wealth_service.recurring.dto;

import com.finance.wealth_service.recurring.entity.RecurringFrequency;
import com.finance.wealth_service.recurring.entity.RecurringMode;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Accounts, buckets and {@code endsOn} follow JSON Merge Patch, so omitted keeps the value and null removes it.
 * Jackson calls a setter only for keys in the body, so their setters record that the key was sent.
 * Every other field keeps its value when null.
 */
public class UpdateRecurringRequest {
    @Size(max = 255)
    @Pattern(regexp = ".*\\S.*", message = "must not be blank")
    private String name;

    private UUID fromAccountId;
    private boolean fromAccountIdSent;

    private UUID fromBucketId;
    private boolean fromBucketIdSent;

    private UUID toAccountId;
    private boolean toAccountIdSent;

    private UUID toBucketId;
    private boolean toBucketIdSent;

    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal transactionAmount;

    private TransactionCategory category;

    private RecurringFrequency frequency;

    @Min(1)
    @Max(31)
    private Integer day;

    private LocalDate startsOn;

    private LocalDate endsOn;
    private boolean endsOnSent;

    private RecurringMode mode;

    @PastOrPresent
    private LocalDate asOf;

    private Long version;

    public void setName(String name) {
        this.name = name;
    }

    public void setFromAccountId(UUID fromAccountId) {
        this.fromAccountId = fromAccountId;
        this.fromAccountIdSent = true;
    }

    public void setFromBucketId(UUID fromBucketId) {
        this.fromBucketId = fromBucketId;
        this.fromBucketIdSent = true;
    }

    public void setToAccountId(UUID toAccountId) {
        this.toAccountId = toAccountId;
        this.toAccountIdSent = true;
    }

    public void setToBucketId(UUID toBucketId) {
        this.toBucketId = toBucketId;
        this.toBucketIdSent = true;
    }

    public void setTransactionAmount(BigDecimal transactionAmount) {
        this.transactionAmount = transactionAmount;
    }

    public void setCategory(TransactionCategory category) {
        this.category = category;
    }

    public void setFrequency(RecurringFrequency frequency) {
        this.frequency = frequency;
    }

    public void setDay(Integer day) {
        this.day = day;
    }

    public void setStartsOn(LocalDate startsOn) {
        this.startsOn = startsOn;
    }

    public void setEndsOn(LocalDate endsOn) {
        this.endsOn = endsOn;
        this.endsOnSent = true;
    }

    public void setMode(RecurringMode mode) {
        this.mode = mode;
    }

    public void setAsOf(LocalDate asOf) {
        this.asOf = asOf;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public String name() {
        return name;
    }

    public UUID fromAccountId() {
        return fromAccountId;
    }

    public boolean fromAccountIdSent() {
        return fromAccountIdSent;
    }

    public UUID fromBucketId() {
        return fromBucketId;
    }

    public boolean fromBucketIdSent() {
        return fromBucketIdSent;
    }

    public UUID toAccountId() {
        return toAccountId;
    }

    public boolean toAccountIdSent() {
        return toAccountIdSent;
    }

    public UUID toBucketId() {
        return toBucketId;
    }

    public boolean toBucketIdSent() {
        return toBucketIdSent;
    }

    public BigDecimal transactionAmount() {
        return transactionAmount;
    }

    public TransactionCategory category() {
        return category;
    }

    public RecurringFrequency frequency() {
        return frequency;
    }

    public Integer day() {
        return day;
    }

    public LocalDate startsOn() {
        return startsOn;
    }

    public LocalDate endsOn() {
        return endsOn;
    }

    public boolean endsOnSent() {
        return endsOnSent;
    }

    public RecurringMode mode() {
        return mode;
    }

    /** The day an offline device made the schedule change, or null for today. */
    public LocalDate asOf() {
        return asOf;
    }

    /** Null applies the edit whatever the stored version. */
    public Long version() {
        return version;
    }

    public boolean changesSchedule() {
        return frequency != null || day != null || startsOn != null || endsOnSent;
    }
}
