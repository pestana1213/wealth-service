package com.finance.wealth_service.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Registers every series for every tag value at startup, so each one is exposed at 0
 * and a rate() or increase() over it has a starting point before its first event.
 */
@Component
public class WealthMetrics {
    public static final String TRANSACTIONS = "wealth.transactions";
    public static final String TRANSACTION_DURATION = "wealth.transaction.duration";
    public static final String DASHBOARD_DURATION = "wealth.dashboard.duration";
    public static final String DASHBOARD_FAILURES = "wealth.dashboard.failures";
    public static final String RECURRING = "wealth.recurring";
    public static final String RECURRING_AUTO_DURATION = "wealth.recurring.auto.duration";
    public static final String SNAPSHOT_DURATION = "wealth.snapshot.duration";
    public static final String SNAPSHOT_ROWS = "wealth.snapshot.rows";
    public static final String STALE_EDITS = "wealth.stale.edits";

    private final MeterRegistry registry;

    public WealthMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (TransactionOutcome outcome : TransactionOutcome.values()) {
            transactions(outcome);
            transactionDuration(outcome);
        }
        for (DashboardResult result : DashboardResult.values()) {
            dashboardDuration(result);
        }
        for (DashboardFailure reason : DashboardFailure.values()) {
            dashboardFailures(reason);
        }
        for (RecurringOperation operation : RecurringOperation.values()) {
            for (RecurringResult result : operation.results()) {
                recurring(operation, result);
            }
        }
        for (StaleRecord record : StaleRecord.values()) {
            staleEdits(record);
        }
        for (SnapshotResult result : SnapshotResult.values()) {
            snapshotDuration(result);
        }
        snapshotRows();
        for (AutoRunResult result : AutoRunResult.values()) {
            autoRunDuration(result);
        }
    }

    public void recordTransaction(TransactionOutcome outcome, long elapsedNanos) {
        transactions(outcome).increment();
        transactionDuration(outcome).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    public void recordDashboard(DashboardResult result, long elapsedNanos) {
        dashboardDuration(result).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    public void recordDashboardFailure(DashboardFailure reason) {
        dashboardFailures(reason).increment();
    }

    /** Throws IllegalArgumentException when {@code result} is not in {@code operation.results()}. */
    public void recordRecurring(RecurringOperation operation, RecurringResult result) {
        if (!operation.results().contains(result)) {
            throw new IllegalArgumentException(
                    "Recurring operation " + operation.tag() + " does not record result " + result.tag());
        }
        recurring(operation, result).increment();
    }

    public void recordAutoRun(AutoRunResult result, long elapsedNanos) {
        autoRunDuration(result).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    /** An edit refused because another device changed the record since the version it was based on. */
    public void recordStaleEdit(StaleRecord record) {
        staleEdits(record).increment();
    }

    public void recordSnapshot(SnapshotResult result, long elapsedNanos) {
        snapshotDuration(result).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    /** Rows one snapshot returned, all lists together. The snapshot duration grows with it. */
    public void recordSnapshotRows(int rows) {
        snapshotRows().record(rows);
    }

    // Micrometer returns the already registered meter for the same name and tags.

    private Counter transactions(TransactionOutcome outcome) {
        return Counter.builder(TRANSACTIONS).tag("outcome", outcome.tag()).register(registry);
    }

    private Timer transactionDuration(TransactionOutcome outcome) {
        return Timer.builder(TRANSACTION_DURATION).tag("outcome", outcome.tag()).publishPercentileHistogram()
                .register(registry);
    }

    private Timer dashboardDuration(DashboardResult result) {
        return Timer.builder(DASHBOARD_DURATION).tag("result", result.tag()).publishPercentileHistogram()
                .register(registry);
    }

    private Counter dashboardFailures(DashboardFailure reason) {
        return Counter.builder(DASHBOARD_FAILURES).tag("reason", reason.tag()).register(registry);
    }

    private Counter recurring(RecurringOperation operation, RecurringResult result) {
        return Counter.builder(RECURRING).tag("operation", operation.tag()).tag("result", result.tag())
                .register(registry);
    }

    private Timer autoRunDuration(AutoRunResult result) {
        return Timer.builder(RECURRING_AUTO_DURATION).tag("result", result.tag()).publishPercentileHistogram()
                .register(registry);
    }

    private Counter staleEdits(StaleRecord record) {
        return Counter.builder(STALE_EDITS).tag("record", record.tag()).register(registry);
    }

    private Timer snapshotDuration(SnapshotResult result) {
        return Timer.builder(SNAPSHOT_DURATION).tag("result", result.tag()).publishPercentileHistogram()
                .register(registry);
    }

    private DistributionSummary snapshotRows() {
        return DistributionSummary.builder(SNAPSHOT_ROWS).publishPercentileHistogram().register(registry);
    }
}
