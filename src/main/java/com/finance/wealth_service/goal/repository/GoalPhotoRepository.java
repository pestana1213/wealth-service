package com.finance.wealth_service.goal.repository;

import com.finance.wealth_service.goal.dto.GoalPhotoResponse;
import com.finance.wealth_service.goal.entity.GoalPhoto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GoalPhotoRepository extends JpaRepository<GoalPhoto, UUID> {

    /** Oldest first, archived buckets included. Never loads the bytes, unlike the entity. */
    @Query("""
            SELECT new com.finance.wealth_service.goal.dto.GoalPhotoResponse(p.id, p.goalId, p.createdAt)
            FROM GoalPhoto p
            JOIN Goal g ON g.id = p.goalId
            JOIN Bucket b ON b.id = g.bucketId
            WHERE b.userId = :userId
            ORDER BY p.createdAt, p.id""")
    List<GoalPhotoResponse> findAllForSnapshot(@Param("userId") UUID userId);

    @Query(value = """
            SELECT p.* FROM goal_photos p
            JOIN goals g ON g.id = p.goal_id
            JOIN buckets b ON b.id = g.bucket_id
            JOIN users u ON u.id = b.user_id
            WHERE p.id = :photoId AND u.subject = :subject AND u.issuer = :issuer""",
            nativeQuery = true)
    Optional<GoalPhoto> findOwnedBy(@Param("photoId") UUID photoId,
                                    @Param("subject") String subject,
                                    @Param("issuer") String issuer);

    Optional<GoalPhoto> findByIdAndGoalId(UUID id, UUID goalId);

    long countByGoalId(UUID goalId);

    /** Returns how many rows went, without loading the bytes as a derived delete would. */
    @Modifying
    @Query("DELETE FROM GoalPhoto p WHERE p.id = :photoId AND p.goalId = :goalId")
    int deletePhoto(@Param("photoId") UUID photoId, @Param("goalId") UUID goalId);
}
