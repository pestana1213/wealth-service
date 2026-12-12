package com.finance.wealth_service.recurring.actions;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Hands the AUTO job's workers one owner at a time and leases that owner's
 * recurrings, so two workers never record the same owner.
 */
@Component
class AutoClaims {

    private static final Logger log = LoggerFactory.getLogger(AutoClaims.class);

    /** No row: no owner is left. One row of nulls: another worker leased the owner first. */
    private static final String CLAIM = """
            WITH owner AS (
                SELECT u.id FROM users u
                WHERE EXISTS (SELECT 1 FROM recurring d
                              WHERE d.user_id = u.id
                                AND d.mode = 'AUTO' AND d.next_on <= :today
                                AND d.auto_run IS DISTINCT FROM :run
                                AND (d.auto_tried_on IS DISTINCT FROM :today OR d.auto_attempts < :maxAttempts))
                  AND NOT EXISTS (SELECT 1 FROM recurring l
                                  WHERE l.user_id = u.id AND l.auto_claimed_until > now())
                ORDER BY u.id
                LIMIT 1
                FOR NO KEY UPDATE OF u SKIP LOCKED),
            claimed AS (
                UPDATE recurring r
                SET auto_attempts = CASE WHEN r.auto_tried_on = :today THEN r.auto_attempts + 1 ELSE 1 END,
                    auto_tried_on = :today,
                    auto_run = :run,
                    auto_claimed_until = now() + make_interval(secs => :leaseSeconds)
                FROM owner
                WHERE r.user_id = owner.id
                  AND r.mode = 'AUTO' AND r.next_on <= :today
                  AND r.auto_run IS DISTINCT FROM :run
                  AND (r.auto_tried_on IS DISTINCT FROM :today OR r.auto_attempts < :maxAttempts)
                  AND (r.auto_claimed_until IS NULL OR r.auto_claimed_until <= now())
                RETURNING r.id, r.next_on)
            SELECT claimed.id, claimed.next_on
            FROM owner LEFT JOIN claimed ON true""";

    private static final String RELEASE = """
            UPDATE recurring SET auto_claimed_until = NULL
            WHERE id IN (:ids) AND auto_run = :run""";

    private final JdbcClient jdbc;

    AutoClaims(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A claimed recurring and the occurrence it is due from. */
    record ClaimedRecurring(UUID id, LocalDate nextOn) {
        /** Oldest due first. */
        static final Comparator<ClaimedRecurring> DUE_ORDER =
                Comparator.comparing(ClaimedRecurring::nextOn).thenComparing(ClaimedRecurring::id);
    }

    /** The next owner's recurrings, claimed and leased. Empty when no owner is left. */
    List<ClaimedRecurring> claim(LocalDate today, UUID run, int maxAttempts, Duration lease) {
        return Stream.generate(() -> claimOnce(today, run, maxAttempts, lease))
                .filter(rows -> !lostToAnotherWorker(rows))
                .findFirst()
                .orElseThrow()
                .stream()
                .filter(row -> Objects.nonNull(row.id()))
                .toList();
    }

    /** Ends the lease, unless another run has claimed the recurring since. */
    void release(UUID run, List<UUID> ids) {
        if (ids.isEmpty()) {
            return;
        }
        try {
            jdbc.sql(RELEASE).param("ids", ids).param("run", run).update();
        } catch (RuntimeException exception) {
            log.warn("Could not release the lease on AUTO recurrings {}; it expires on its own", ids, exception);
        }
    }

    private List<ClaimedRecurring> claimOnce(LocalDate today, UUID run, int maxAttempts, Duration lease) {
        return jdbc.sql(CLAIM)
                .param("today", today)
                .param("run", run)
                .param("maxAttempts", maxAttempts)
                .param("leaseSeconds", lease.toMillis() / 1000.0)
                .query((resultSet, rowNumber) -> new ClaimedRecurring(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("next_on", LocalDate.class)))
                .list();
    }

    private static boolean lostToAnotherWorker(List<ClaimedRecurring> rows) {
        return rows.size() == 1 && rows.getFirst().id() == null;
    }
}
