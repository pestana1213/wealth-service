package com.finance.wealth_service.goal.repository;

import com.finance.wealth_service.goal.dto.CompletedGoalRow;
import com.finance.wealth_service.goal.entity.Goal;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GoalRepository extends JpaRepository<Goal, UUID> {
    /** Open goals of active buckets. */
    @Query(value = """
            SELECT g.* FROM goals g
            JOIN buckets b ON b.id = g.bucket_id
            WHERE b.user_id = :userId AND b.archived = false AND g.completed_on IS NULL
            ORDER BY g.goal_objective""",
            nativeQuery = true)
    List<Goal> findByUserId(@Param("userId") UUID userId);

    @Query(value = """
            SELECT g.* FROM goals g
            JOIN buckets b ON b.id = g.bucket_id
            JOIN users u ON u.id = b.user_id
            WHERE g.id = :goalId AND u.subject = :subject AND u.issuer = :issuer""",
            nativeQuery = true)
    Optional<Goal> findOwnedBy(@Param("goalId") UUID goalId,
                               @Param("subject") String subject,
                               @Param("issuer") String issuer);

    @Query(value = """
        SELECT g.* FROM goals g
        JOIN buckets b ON b.id = g.bucket_id
        WHERE b.user_id = :userId""", nativeQuery = true)
    List<Goal> findAllForSnapshot(@Param("userId") UUID userId);

    /**
     * Holds the goal until the caller's transaction ends, so a completion sent twice moves money
     * once and two uploads cannot both be the tenth photo.
     */
    @Query(value = """
            SELECT g.* FROM goals g
            JOIN buckets b ON b.id = g.bucket_id
            JOIN users u ON u.id = b.user_id
            WHERE g.id = :goalId AND u.subject = :subject AND u.issuer = :issuer
            FOR UPDATE OF g""",
            nativeQuery = true)
    Optional<Goal> findOwnedByForUpdate(@Param("goalId") UUID goalId,
                                        @Param("subject") String subject,
                                        @Param("issuer") String issuer);

    /** Archived buckets included. A reversed expense counts as none. */
    @Query("""
            SELECT new com.finance.wealth_service.goal.dto.CompletedGoalRow(
                g.id, b.id, b.name, b.archived, g.goalAmount, g.goalObjective, g.completedOn,
                t.transactionAmount, g.version)
            FROM Goal g
            JOIN Bucket b ON b.id = g.bucketId
            LEFT JOIN Transaction t ON t.id = g.spentTransactionId
                AND NOT EXISTS (SELECT 1 FROM Transaction r WHERE r.reversalOf = g.spentTransactionId)
            WHERE b.userId = :userId AND g.completedOn IS NOT NULL
            ORDER BY g.completedOn DESC, g.id""")
    List<CompletedGoalRow> findCompleted(@Param("userId") UUID userId);
}
