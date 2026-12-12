package com.finance.wealth_service.recurring.repository;

import com.finance.wealth_service.recurring.entity.Recurring;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecurringRepository extends JpaRepository<Recurring, UUID> {

    @Query(value = """
        SELECT r.* FROM recurring r
        JOIN users u ON u.id = r.user_id
        WHERE r.id = :id AND u.subject = :sub AND u.issuer = :issuer""",
        nativeQuery = true)
    Optional<Recurring> findRecurringByIdForUser(@Param("sub") String sub,
                                                 @Param("issuer") String issuer,
                                                 @Param("id") UUID recurringId);

    @Query(value = """
        SELECT r.* FROM recurring r
        JOIN users u ON u.id = r.user_id
        WHERE u.subject = :sub AND u.issuer = :issuer
        ORDER BY r.next_on NULLS LAST, r.name, r.id""",
        nativeQuery = true)
    List<Recurring> findAllForUser(@Param("sub") String sub,
                                   @Param("issuer") String issuer);

    /** CONFIRM recurrings due by {@code today}, and AUTO ones the job could not record. */
    @Query(value = """
        SELECT r.* FROM recurring r
        JOIN users u ON u.id = r.user_id
        WHERE u.subject = :sub AND u.issuer = :issuer
        AND r.next_on <= :today
        AND (r.mode = 'CONFIRM' OR (r.mode = 'AUTO' AND r.pending_reason IS NOT NULL))""",
        nativeQuery = true)
    List<Recurring> findDueForUser(@Param("sub") String sub,
                                   @Param("issuer") String issuer,
                                   @Param("today") LocalDate today);
}
