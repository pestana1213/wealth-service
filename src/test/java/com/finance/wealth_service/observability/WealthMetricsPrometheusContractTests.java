package com.finance.wealth_service.observability;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins the Prometheus series names and labels that the Grafana dashboard queries.
 * The dashboard is raw PromQL, so a rename in Java leaves its panels empty without an error.
 */
class WealthMetricsPrometheusContractTests {

    private String scrape(TransactionOutcome... outcomes) {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        WealthMetrics metrics = new WealthMetrics(registry);
        for (TransactionOutcome outcome : outcomes) {
            metrics.recordTransaction(outcome, 1_000_000);
        }
        metrics.recordDashboard(DashboardResult.OK, 1_000_000);
        metrics.recordDashboard(DashboardResult.NOT_FOUND, 1_000_000);
        metrics.recordDashboardFailure(DashboardFailure.NOT_FOUND);
        metrics.recordDashboardFailure(DashboardFailure.ERROR);
        metrics.recordRecurring(RecurringOperation.CREATE, RecurringResult.CREATED);
        metrics.recordRecurring(RecurringOperation.CREATE, RecurringResult.NOT_FOUND);
        metrics.recordSnapshot(SnapshotResult.OK, 1_000_000);
        metrics.recordSnapshot(SnapshotResult.NOT_FOUND, 1_000_000);
        metrics.recordSnapshotRows(5_000);
        metrics.recordStaleEdit(StaleRecord.ACCOUNT);
        metrics.recordStaleEdit(StaleRecord.RECURRING);
        metrics.recordRecurring(RecurringOperation.AUTO, RecurringResult.RECORDED);
        metrics.recordRecurring(RecurringOperation.AUTO, RecurringResult.REFUSED);
        metrics.recordAutoRun(AutoRunResult.OK, 1_000_000);
        metrics.recordAutoRun(AutoRunResult.ERROR, 1_000_000);
        return registry.scrape();
    }

    @Test
    void exposesEverySeriesAtZeroBeforeAnythingIsRecorded() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        new WealthMetrics(registry);
        String scrape = registry.scrape();

        List<Pattern> expected = new ArrayList<>();
        for (TransactionOutcome outcome : TransactionOutcome.values()) {
            expected.add(zero("wealth_transactions_total", "outcome", outcome.tag()));
            expected.add(zero("wealth_transaction_duration_seconds_count", "outcome", outcome.tag()));
        }
        for (DashboardResult result : DashboardResult.values()) {
            expected.add(zero("wealth_dashboard_duration_seconds_count", "result", result.tag()));
        }
        for (DashboardFailure reason : DashboardFailure.values()) {
            expected.add(zero("wealth_dashboard_failures_total", "reason", reason.tag()));
        }
        int recurringSeries = 0;
        for (RecurringOperation operation : RecurringOperation.values()) {
            for (RecurringResult result : operation.results()) {
                expected.add(zero("wealth_recurring_total", "operation", operation.tag(), "result", result.tag()));
                recurringSeries++;
            }
        }
        for (StaleRecord record : StaleRecord.values()) {
            expected.add(zero("wealth_stale_edits_total", "record", record.tag()));
        }
        for (SnapshotResult result : SnapshotResult.values()) {
            expected.add(zero("wealth_snapshot_duration_seconds_count", "result", result.tag()));
        }
        expected.add(zero("wealth_snapshot_rows_count"));
        for (AutoRunResult result : AutoRunResult.values()) {
            expected.add(zero("wealth_recurring_auto_duration_seconds_count", "result", result.tag()));
        }

        for (Pattern series : expected) {
            assertThat(scrape).containsPattern(series);
        }
        assertThat(scrape.lines().filter(line -> line.startsWith("wealth_recurring_total{")))
                .hasSize(recurringSeries);
        assertThat(scrape).containsPattern(
                "(?m)^wealth_recurring_total\\{[^}]*operation=\"auto\",[^}]*result=\"refused\"[^}]*} 0\\.0$");
        assertThat(scrape).containsPattern(
                "(?m)^wealth_transactions_total\\{[^}]*outcome=\"conflict\"[^}]*} 0\\.0$");
        assertThat(scrape).containsPattern(
                "(?m)^wealth_stale_edits_total\\{[^}]*record=\"goal\"[^}]*} 0\\.0$");
        assertThat(scrape).doesNotContainPattern(
                "wealth_recurring_total\\{[^}]*operation=\"create\",[^}]*result=\"refused\"");
    }

    @Test
    void refusesAResultItsOperationDoesNotList() {
        WealthMetrics metrics = new WealthMetrics(new PrometheusMeterRegistry(PrometheusConfig.DEFAULT));

        assertThatThrownBy(() -> metrics.recordRecurring(RecurringOperation.CREATE, RecurringResult.REFUSED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void countsRecurringByResult() {
        String scrape = scrape(TransactionOutcome.CREATED);
        assertThat(seriesNames(scrape)).contains("wealth_recurring_total");
        assertThat(scrape).contains("wealth_recurring_total{");
        assertThat(scrape).contains("result=\"created\"");
        assertThat(scrape).contains("result=\"not_found\"");
        assertThat(scrape).contains("operation=\"create\"");
    }

    @Test
    void countsAutoRecurringOccurrencesByResult() {
        String scrape = scrape(TransactionOutcome.CREATED);
        assertThat(scrape).containsPattern(
                "wealth_recurring_total\\{[^}]*operation=\"auto\"[^}]*result=\"recorded\"[^}]*} 1\\.0");
        assertThat(scrape).containsPattern(
                "wealth_recurring_total\\{[^}]*operation=\"auto\"[^}]*result=\"refused\"[^}]*} 1\\.0");
    }

    @Test
    void timesAutoRunsByResult() {
        String scrape = scrape(TransactionOutcome.CREATED);
        assertThat(seriesNames(scrape)).contains(
                "wealth_recurring_auto_duration_seconds_bucket",
                "wealth_recurring_auto_duration_seconds_count");
        assertThat(scrape).containsPattern("wealth_recurring_auto_duration_seconds_count\\{[^}]*result=\"ok\"");
        assertThat(scrape).containsPattern("wealth_recurring_auto_duration_seconds_count\\{[^}]*result=\"error\"");
    }

    @Test
    void countsStaleEditsByRecord() {
        String scrape = scrape(TransactionOutcome.CREATED);
        assertThat(seriesNames(scrape)).contains("wealth_stale_edits_total");
        assertThat(scrape).containsPattern("wealth_stale_edits_total\\{[^}]*record=\"account\"[^}]*} 1\\.0");
        assertThat(scrape).containsPattern("wealth_stale_edits_total\\{[^}]*record=\"recurring\"[^}]*} 1\\.0");
    }

    @Test
    void timesSnapshotsByResultAndCountsTheirRows() {
        String scrape = scrape(TransactionOutcome.CREATED);
        assertThat(seriesNames(scrape)).contains(
                "wealth_snapshot_duration_seconds_bucket",
                "wealth_snapshot_rows_bucket",
                "wealth_snapshot_rows_sum",
                "wealth_snapshot_rows_count");
        assertThat(scrape).contains("wealth_snapshot_duration_seconds_count{");
        assertThat(scrape).containsPattern("wealth_snapshot_duration_seconds_count\\{[^}]*result=\"ok\"");
        assertThat(scrape).containsPattern("wealth_snapshot_duration_seconds_count\\{[^}]*result=\"not_found\"");
    }

    @Test
    void exposesCountersUnderTheNamesTheDashboardQueries() {
        Set<String> names = seriesNames(scrape(TransactionOutcome.values()));
        assertThat(names).contains(
                "wealth_transactions_total",
                "wealth_dashboard_failures_total",
                "wealth_transaction_duration_seconds_bucket",
                "wealth_dashboard_duration_seconds_bucket");
    }

    @Test
    void tagsTransactionsByOutcomeSoTheConflictPanelCanSplitOnIt() {
        String scrape = scrape(TransactionOutcome.values());
        assertThat(scrape).contains("wealth_transactions_total{");
        assertThat(scrape).containsPattern("wealth_transactions_total\\{[^}]*outcome=\"created\"[^}]*} 1\\.0");
        assertThat(scrape).containsPattern("wealth_transactions_total\\{[^}]*outcome=\"invalid\"[^}]*} 1\\.0");
        assertThat(scrape).containsPattern("wealth_transactions_total\\{[^}]*outcome=\"conflict\"[^}]*} 1\\.0");
    }

    @Test
    void tagsDashboardByResultAndFailuresByReason() {
        String scrape = scrape(TransactionOutcome.CREATED);
        assertThat(scrape).contains("result=\"ok\"");
        assertThat(scrape).contains("result=\"not_found\"");
        assertThat(scrape).contains("reason=\"not_found\"");
        assertThat(scrape).contains("reason=\"error\"");
    }

    @Test
    void publishesBucketsSoTheDashboardCanUseHistogramQuantiles() {
        String scrape = scrape(TransactionOutcome.CREATED);
        assertThat(scrape).contains("wealth_transaction_duration_seconds_bucket{");
        assertThat(scrape).contains("wealth_dashboard_duration_seconds_bucket{");
    }

    /** A whole scrape line for the series with these labels, in this order, and value 0. */
    private static Pattern zero(String name, String... labels) {
        StringBuilder regex = new StringBuilder("(?m)^").append(Pattern.quote(name));
        if (labels.length > 0) {
            regex.append("\\{[^}]*");
            for (int i = 0; i < labels.length; i += 2) {
                regex.append(labels[i]).append("=\"").append(labels[i + 1]).append("\"[^}]*");
            }
            regex.append('}');
        }
        regex.append(" 0(\\.0)?$");
        return Pattern.compile(regex.toString());
    }

    private Set<String> seriesNames(String scrape) {
        Set<String> names = new TreeSet<>();
        for (String line : scrape.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int brace = line.indexOf('{');
            int space = line.indexOf(' ');
            int end = brace < 0 ? space : (space < 0 ? brace : Math.min(brace, space));
            if (end > 0) {
                names.add(line.substring(0, end));
            }
        }
        return names;
    }
}
