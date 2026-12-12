package com.finance.wealth_service.recurring.actions;

import com.finance.wealth_service.account.port.UserPort;
import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.WealthException;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.recurring.actions.AutoClaims.ClaimedRecurring;
import com.finance.wealth_service.recurring.entity.Recurring;
import com.finance.wealth_service.recurring.entity.RecurringMode;
import com.finance.wealth_service.recurring.repository.RecurringRepository;
import com.finance.wealth_service.transaction.actions.CreateTransactionAction;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Records every due AUTO occurrence, oldest first, through the same movement as a
 * confirm. Workers claim one owner at a time from {@link AutoClaims}. Each occurrence
 * is its own transaction, so a refusal rolls back only that one and holds the rest of
 * its schedule until a later run.
 */
@Service
public class RecordAutoOccurrencesAction {

    private static final Logger log = LoggerFactory.getLogger(RecordAutoOccurrencesAction.class);
    private static final String OPERATION = "auto";
    private static final String UNKNOWN_REASON = "This occurrence could not be recorded";

    private final RecurringRepository recurringRepository;
    private final TransactionRepository transactions;
    private final CreateTransactionAction createTransaction;
    private final UserPort userPort;
    private final TransactionTemplate transactionTemplate;
    private final WealthMetrics metrics;
    private final AutoClaims claims;
    private final int workers;
    private final int maxAttempts;
    private final Duration lease;

    public RecordAutoOccurrencesAction(RecurringRepository recurringRepository,
                                       TransactionRepository transactions,
                                       CreateTransactionAction createTransaction,
                                       UserPort userPort,
                                       TransactionTemplate transactionTemplate,
                                       WealthMetrics metrics,
                                       AutoClaims claims,
                                       @Value("${RECURRING_AUTO_WORKERS:4}") int workers,
                                       @Value("${RECURRING_AUTO_ATTEMPTS:3}") int maxAttempts,
                                       @Value("${RECURRING_AUTO_LEASE:PT15M}") Duration lease,
                                       @Value("${spring.datasource.hikari.maximum-pool-size:10}") int poolSize) {
        if (workers < 1) {
            throw new IllegalArgumentException("RECURRING_AUTO_WORKERS must be at least 1, was " + workers);
        }
        if (workers >= poolSize) {
            throw new IllegalArgumentException("RECURRING_AUTO_WORKERS (" + workers
                    + ") must be below spring.datasource.hikari.maximum-pool-size (" + poolSize
                    + "), so requests keep a connection while the job runs");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("RECURRING_AUTO_ATTEMPTS must be at least 1, was " + maxAttempts);
        }
        if (lease == null || !lease.isPositive()) {
            throw new IllegalArgumentException("RECURRING_AUTO_LEASE must be positive, was " + lease);
        }
        this.recurringRepository = recurringRepository;
        this.transactions = transactions;
        this.createTransaction = createTransaction;
        this.userPort = userPort;
        this.transactionTemplate = transactionTemplate;
        this.metrics = metrics;
        this.claims = claims;
        this.workers = workers;
        this.maxAttempts = maxAttempts;
        this.lease = lease;
    }

    /** Counts for one run. {@code recurrings} is how many it claimed. */
    public record AutoRun(int recurrings, int recorded, int refused, int conflicts, int failed) {

        public static final AutoRun NONE = new AutoRun(0, 0, 0, 0, 0);

        static final AutoRun RECORDED = new AutoRun(0, 1, 0, 0, 0);
        static final AutoRun REFUSED = new AutoRun(0, 0, 1, 0, 0);
        static final AutoRun CONFLICT = new AutoRun(0, 0, 0, 1, 0);
        static final AutoRun FAILED = new AutoRun(0, 0, 0, 0, 1);

        public AutoRun plus(AutoRun other) {
            return new AutoRun(recurrings + other.recurrings, recorded + other.recorded, refused + other.refused,
                    conflicts + other.conflicts, failed + other.failed);
        }
    }

    public AutoRun execute(LocalDate today) {
        UUID run = UUID.randomUUID();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<AutoRun>> running = IntStream.range(0, workers)
                    .mapToObj(worker -> CompletableFuture.supplyAsync(() -> work(today, run), executor))
                    .toList();
            return running.stream()
                    .map(CompletableFuture::join)
                    .reduce(AutoRun.NONE, AutoRun::plus);
        }
    }

    /** One worker: claims owners one at a time and records each, until no owner is left. */
    private AutoRun work(LocalDate today, UUID run) {
        return Stream.generate(() -> claims.claim(today, run, maxAttempts, lease))
                .takeWhile(claimed -> !claimed.isEmpty())
                .map(claimed -> recordOwner(claimed, today, run))
                .reduce(AutoRun.NONE, AutoRun::plus);
    }

    /** Records one owner's claimed recurrings, oldest due first, then ends the lease. */
    private AutoRun recordOwner(List<ClaimedRecurring> claimed, LocalDate today, UUID run) {
        try {
            return claimed.stream()
                    .sorted(ClaimedRecurring.DUE_ORDER)
                    .map(recurring -> recordDue(recurring.id(), today))
                    .reduce(new AutoRun(claimed.size(), 0, 0, 0, 0), AutoRun::plus);
        } finally {
            claims.release(run, claimed.stream().map(ClaimedRecurring::id).toList());
        }
    }

    /** Records the recurring's due occurrences in order, stopping at the first one not recorded. */
    private AutoRun recordDue(UUID recurringId, LocalDate today) {
        return Stream.iterate(Tried.START, tried -> tried != Tried.DONE,
                        tried -> tried.goOn() ? tryNext(recurringId, today) : Tried.DONE)
                .map(Tried::counted)
                .reduce(AutoRun.NONE, AutoRun::plus);
    }

    /** Tries the oldest due occurrence in a transaction of its own. */
    private Tried tryNext(UUID recurringId, LocalDate today) {
        Attempt attempt = new Attempt();
        Step step;
        try {
            step = transactionTemplate.execute(_ -> recordNext(recurringId, today, attempt));
        } catch (ConflictException | OptimisticLockingFailureException | DataIntegrityViolationException exception) {
            metrics.recordRecurring(OPERATION, "conflict");
            log.warn("Occurrence {} of recurring {} was handled concurrently; left for a later run: {}",
                    attempt.occurrence, recurringId, exception.getMessage());
            return Tried.last(AutoRun.CONFLICT);
        } catch (WealthException refusal) {
            metrics.recordRecurring(OPERATION, "refused");
            log.info("Occurrence {} of recurring {} was refused and stays pending: {}",
                    attempt.occurrence, recurringId, refusal.getMessage());
            hold(recurringId, attempt.occurrence, refusal.getMessage());
            return Tried.last(AutoRun.REFUSED);
        } catch (RuntimeException exception) {
            metrics.recordRecurring(OPERATION, "failed");
            log.error("Could not record occurrence {} of recurring {}", attempt.occurrence, recurringId, exception);
            return Tried.last(AutoRun.FAILED);
        }
        return switch (step) {
            case NOTHING_DUE -> Tried.last(AutoRun.NONE);
            case RECORDED -> {
                metrics.recordRecurring(OPERATION, "recorded");
                log.debug("Recorded occurrence {} of recurring {}", attempt.occurrence, recurringId);
                yield new Tried(AutoRun.RECORDED, true);
            }
            case ALREADY_RECORDED -> {
                log.debug("Occurrence {} of recurring {} was already recorded", attempt.occurrence, recurringId);
                yield new Tried(AutoRun.NONE, true);
            }
        };
    }

    /** One occurrence, in the caller's transaction: the oldest due one, if any. */
    private Step recordNext(UUID recurringId, LocalDate today, Attempt attempt) {
        Recurring recurring = recurringRepository.findById(recurringId).orElse(null);
        if (recurring == null || recurring.getMode() != RecurringMode.AUTO
                || recurring.getNextOn() == null || recurring.getNextOn().isAfter(today)) {
            return Step.NOTHING_DUE;
        }
        LocalDate occurrence = recurring.getNextOn();
        attempt.occurrence = occurrence;

        Step step;
        if (transactions.findByRecurringIdAndOccurrenceOn(recurringId, occurrence).isPresent()) {
            // Recorded by an earlier run that stopped before moving the schedule on.
            step = Step.ALREADY_RECORDED;
        } else {
            AuthenticatedUser owner = userPort.findIdentity(recurring.getUserId())
                    .orElseThrow(() -> new IllegalStateException("The owner of recurring " + recurringId + " was not found"));
            createTransaction.execute(OccurrenceMovement.of(recurring, owner, occurrence,
                    recurring.getTransactionAmount(), occurrence, null));
            step = Step.RECORDED;
        }
        recurring.advance();
        recurringRepository.saveAndFlush(recurring);
        return step;
    }

    /** Keeps the refused occurrence pending with the ledger's reason, in a new transaction. */
    private void hold(UUID recurringId, LocalDate occurrence, String message) {
        String reason = message == null || message.isBlank() ? UNKNOWN_REASON : message;
        try {
            transactionTemplate.executeWithoutResult(_ -> recurringRepository.findById(recurringId)
                    .filter(recurring -> recurring.getMode() == RecurringMode.AUTO)
                    .filter(recurring -> Objects.equals(recurring.getNextOn(), occurrence))
                    .filter(recurring -> !reason.equals(recurring.getPendingReason()))
                    .ifPresent(recurring -> {
                        recurring.holdPending(reason);
                        recurringRepository.saveAndFlush(recurring);
                    }));
        } catch (RuntimeException exception) {
            log.warn("Could not keep the reason occurrence {} of recurring {} is pending", occurrence, recurringId,
                    exception);
        }
    }

    private enum Step { NOTHING_DUE, RECORDED, ALREADY_RECORDED }

    /** The occurrence being tried, known to the caller even when its transaction throws. */
    private static final class Attempt {
        LocalDate occurrence;
    }

    /** What one try counts for, and whether the next occurrence is tried after it. */
    private record Tried(AutoRun counted, boolean goOn) {
        static final Tried START = new Tried(AutoRun.NONE, true);
        static final Tried DONE = new Tried(AutoRun.NONE, false);

        static Tried last(AutoRun counted) {
            return new Tried(counted, false);
        }
    }
}
