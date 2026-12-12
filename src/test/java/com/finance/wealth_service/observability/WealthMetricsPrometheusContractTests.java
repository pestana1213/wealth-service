package com.finance.wealth_service.observability;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the Prometheus series names and labels that the Grafana dashboard
 * queries. The dashboard is raw PromQL, so a rename in Java code would
 * otherwise leave the panels silently empty.
 */
class WealthMetricsPrometheusContractTests {

    private String scrape(String... outcomes) {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        WealthMetrics metrics = new WealthMetrics(registry);
        for (String outcome : outcomes) {
            metrics.recordTransaction(outcome, 1_000_000);
        }
        metrics.recordDashboard("ok", 1_000_000);
        metrics.recordDashboard("not_found", 1_000_000);
        metrics.recordDashboardFailure("not_found");
        metrics.recordDashboardFailure("error");
        metrics.recordRecurring("create", "created");
        metrics.recordRecurring("create", "not_found");
        metrics.recordSnapshot("ok", 1_000_000);
        metrics.recordSnapshot("not_found", 1_000_000);
        metrics.recordSnapshotRows(5_000);
        metrics.recordStaleEdit("account");
        metrics.recordStaleEdit("recurring");
        metrics.recordRecurring("auto", "recorded");
        metrics.recordRecurring("auto", "refused");
        metrics.recordAutoRun("ok", 1_000_000);
        metrics.recordAutoRun("error", 1_000_000);
        return registry.scrape();
    }

    @Test
    void countsRecurringByResult() {
        String scrape = scrape("created");
        assertThat(seriesNames(scrape)).contains("wealth_recurring_total");
        assertThat(scrape).contains("wealth_recurring_total{");
        assertThat(scrape).contains("result=\"created\"");
        assertThat(scrape).contains("result=\"not_found\"");
        assertThat(scrape).contains("operation=\"create\"");
    }

    @Test
    void countsAutoRecurringOccurrencesByResult() {
        String scrape = scrape("created");
        assertThat(scrape).containsPattern(
                "wealth_recurring_total\\{[^}]*operation=\"auto\"[^}]*result=\"recorded\"");
        assertThat(scrape).containsPattern(
                "wealth_recurring_total\\{[^}]*operation=\"auto\"[^}]*result=\"refused\"");
    }

    @Test
    void timesAutoRunsByResult() {
        String scrape = scrape("created");
        assertThat(seriesNames(scrape)).contains(
                "wealth_recurring_auto_duration_seconds_bucket",
                "wealth_recurring_auto_duration_seconds_count");
        assertThat(scrape).containsPattern("wealth_recurring_auto_duration_seconds_count\\{[^}]*result=\"ok\"");
        assertThat(scrape).containsPattern("wealth_recurring_auto_duration_seconds_count\\{[^}]*result=\"error\"");
    }

    @Test
    void countsStaleEditsByRecord() {
        String scrape = scrape("created");
        assertThat(seriesNames(scrape)).contains("wealth_stale_edits_total");
        assertThat(scrape).containsPattern("wealth_stale_edits_total\\{[^}]*record=\"account\"");
        assertThat(scrape).containsPattern("wealth_stale_edits_total\\{[^}]*record=\"recurring\"");
    }

    @Test
    void timesSnapshotsByResultAndCountsTheirRows() {
        String scrape = scrape("created");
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
        Set<String> names = seriesNames(scrape("created", "invalid", "conflict"));
        assertThat(names).contains(
                "wealth_transactions_total",
                "wealth_dashboard_failures_total",
                "wealth_transaction_duration_seconds_bucket",
                "wealth_dashboard_duration_seconds_bucket");
    }
    @Test
    void tagsTransactionsByOutcomeSoTheConflictPanelCanSplitOnIt() {
        String scrape = scrape("created", "invalid", "conflict");
        assertThat(scrape).contains("wealth_transactions_total{");
        assertThat(scrape).contains("outcome=\"created\"");
        assertThat(scrape).contains("outcome=\"invalid\"");
        assertThat(scrape).contains("outcome=\"conflict\"");
    }

    @Test
    void tagsDashboardByResultAndFailuresByReason() {
        String scrape = scrape("created");
        assertThat(scrape).contains("result=\"ok\"");
        assertThat(scrape).contains("result=\"not_found\"");
        assertThat(scrape).contains("reason=\"not_found\"");
        assertThat(scrape).contains("reason=\"error\"");
    }

    @Test
    void publishesBucketsSoTheDashboardCanUseHistogramQuantiles() {
        String scrape = scrape("created");
        assertThat(scrape).contains("wealth_transaction_duration_seconds_bucket{");
        assertThat(scrape).contains("wealth_dashboard_duration_seconds_bucket{");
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
