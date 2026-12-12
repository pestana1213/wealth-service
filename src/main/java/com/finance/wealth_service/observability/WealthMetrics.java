package com.finance.wealth_service.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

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
    }

    public void recordTransaction(String outcome, long elapsedNanos) {
        Counter.builder(TRANSACTIONS).tag("outcome", outcome).register(registry).increment();
        Timer.builder(TRANSACTION_DURATION).tag("outcome", outcome).publishPercentileHistogram()
                .register(registry).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    public void recordDashboard(String result, long elapsedNanos) {
        Timer.builder(DASHBOARD_DURATION).tag("result", result).publishPercentileHistogram()
                .register(registry).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    public void recordDashboardFailure(String reason) {
        Counter.builder(DASHBOARD_FAILURES).tag("reason", reason).register(registry).increment();
    }

    /**
     * Operation {@code auto} counts the AUTO job's occurrences: {@code recorded},
     * {@code refused}, {@code conflict} or {@code failed}.
     */
    public void recordRecurring(String operation, String result) {
        Counter.builder(RECURRING).tag("operation", operation).tag("result", result)
                .register(registry).increment();
    }

    /** How long one run of the AUTO job took, by result: {@code ok} or {@code error}. */
    public void recordAutoRun(String result, long elapsedNanos) {
        Timer.builder(RECURRING_AUTO_DURATION).tag("result", result).publishPercentileHistogram()
                .register(registry).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    /**
     * An edit refused because it was based on a version of the record that is no longer
     * current: another device changed it since. By {@code record}: account, bucket, goal
     * or recurring.
     */
    public void recordStaleEdit(String record) {
        Counter.builder(STALE_EDITS).tag("record", record).register(registry).increment();
    }

    /** How long one snapshot took, by result: {@code ok}, {@code not_found} or {@code error}. */
    public void recordSnapshot(String result, long elapsedNanos) {
        Timer.builder(SNAPSHOT_DURATION).tag("result", result).publishPercentileHistogram()
                .register(registry).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    /** Rows one snapshot returned, all lists together: what its duration is a function of. */
    public void recordSnapshotRows(int rows) {
        DistributionSummary.builder(SNAPSHOT_ROWS).publishPercentileHistogram()
                .register(registry).record(rows);
    }
}
