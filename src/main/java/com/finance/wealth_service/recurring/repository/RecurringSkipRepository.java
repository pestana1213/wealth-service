package com.finance.wealth_service.recurring.repository;

import com.finance.wealth_service.recurring.entity.RecurringSkip;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecurringSkipRepository extends JpaRepository<RecurringSkip, UUID> {
    @Query(value = """
        SELECT s.* FROM recurring_skips s
        JOIN recurring r ON r.id = s.recurring_id
        WHERE r.user_id = :userId""", nativeQuery = true)
    List<RecurringSkip> findAllForSnapshot(@Param("userId") UUID userId);

    boolean existsByRecurringIdAndOccurrenceOn(UUID recurringId, LocalDate occurrenceOn);

}
