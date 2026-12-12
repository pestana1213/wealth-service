package com.finance.wealth_service.recurring.actions;

import com.finance.wealth_service.observability.WealthMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Runs the AUTO job every hour and once at startup. A run never throws, and one that
 * starts while another is going is skipped.
 */
@Component
public class AutoOccurrencesSchedule {

    private static final Logger log = LoggerFactory.getLogger(AutoOccurrencesSchedule.class);

    private final RecordAutoOccurrencesAction action;
    private final WealthMetrics metrics;
    private final ReentrantLock running = new ReentrantLock();

    public AutoOccurrencesSchedule(RecordAutoOccurrencesAction action, WealthMetrics metrics) {
        this.action = action;
        this.metrics = metrics;
    }

    @Scheduled(cron = "${RECURRING_AUTO_CRON:0 0 * * * *}")
    public void onSchedule() {
        run();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        run();
    }

    void run() {
        if (!running.tryLock()) {
            log.info("AUTO recurring run skipped: the previous one is still running");
            return;
        }
        long started = System.nanoTime();
        try {
            RecordAutoOccurrencesAction.AutoRun run = action.execute(LocalDate.now());
            long elapsed = System.nanoTime() - started;
            metrics.recordAutoRun("ok", elapsed);
            log.info("AUTO recurring run: {} recurrings claimed, {} recorded, {} refused, {} conflicts, {} failed in {} ms",
                    run.recurrings(), run.recorded(), run.refused(), run.conflicts(), run.failed(),
                    elapsed / 1_000_000);
        } catch (RuntimeException exception) {
            metrics.recordAutoRun("error", System.nanoTime() - started);
            log.error("AUTO recurring run failed", exception);
        } finally {
            running.unlock();
        }
    }
}
