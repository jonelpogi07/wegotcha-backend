package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    boolean existsByUserIdAndEventKey(Long userId, String eventKey);

    /** Makes a second action sending the same message wait for the first to finish, so its check sees the row. */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtext(:key), CAST(:userId AS integer))", nativeQuery = true)
    Integer waitForSameMessage(@Param("userId") Long userId, @Param("key") String key);
    boolean existsByUserIdAndEventKeyStartingWithAndCreatedAtAfter(Long userId, String prefix, LocalDateTime after);
    @EntityGraph(attributePaths = "actor")
    Page<Notification> findByUserIdOrderByCreatedAtDescIdDesc(Long userId, Pageable pageable);
    long countByUserIdAndReadAtIsNull(Long userId);
    Optional<Notification> findByIdAndUserId(Long id, Long userId);

    /** One row per help request (each admin has a copy), the unanswered ones first. */
    @Query("""
        SELECT n FROM Notification n WHERE n.id IN
          (SELECT MIN(m.id) FROM Notification m WHERE m.eventKey LIKE 'help:%' GROUP BY m.eventKey)
        ORDER BY CASE WHEN n.readAt IS NULL THEN 0 ELSE 1 END, n.createdAt DESC, n.id DESC""")
    Page<Notification> findHelpRequests(Pageable pageable);

    @Query("SELECT COUNT(DISTINCT n.eventKey) FROM Notification n WHERE n.eventKey LIKE 'help:%' AND n.readAt IS NULL")
    long countOpenHelpRequests();

    /** Answered by one admin is answered for all of them. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE Notification n SET n.readAt = :at WHERE n.readAt IS NULL AND n.eventKey LIKE 'help:%'
          AND n.eventKey = (SELECT m.eventKey FROM Notification m WHERE m.id = :id)""")
    int answerHelpRequest(@Param("id") Long id, @Param("at") LocalDateTime at);

    /** Counts one more gig on the person's newest unread nearby alert made after {@code since}; 0 when there is none. */
    @Modifying
    @Query("""
        UPDATE Notification n SET n.groupCount = COALESCE(n.groupCount, 1) + 1,
          n.title = CONCAT(CAST(COALESCE(n.groupCount, 1) + 1 AS string), ' new gigs near you'),
          n.body = :body, n.link = '/explore?tab=gigs'
        WHERE n.readAt IS NULL AND n.id = (SELECT MAX(m.id) FROM Notification m
          WHERE m.user.id = :userId AND m.type = 'NEARBY_GIG' AND m.readAt IS NULL AND m.createdAt > :since)""")
    int growNearbyAlert(@Param("userId") Long userId, @Param("body") String body, @Param("since") LocalDateTime since);

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :at WHERE n.user.id = :userId AND n.readAt IS NULL")
    int markAllRead(@Param("userId") Long userId, @Param("at") LocalDateTime at);

    /** Delivery jobs nobody can take any more. The rider who has the job keeps the title until the order ends. */
    @Modifying
    @Query(value = """
        UPDATE notifications n SET title = 'Delivery job closed'
        WHERE n.type = 'RIDER_JOB' AND n.title = 'New delivery job nearby' AND n.event_key LIKE 'rider-job:DELIVERY:%'
          AND NOT EXISTS (SELECT 1 FROM merchant_orders o LEFT JOIN partner_riders r ON r.id = o.rider_id
            WHERE CAST(o.id AS text) = split_part(n.event_key, ':', 3)
              AND (o.status = 'SEARCHING_RIDER' AND o.rider_id IS NULL
                OR r.user_id = n.user_id AND o.status IN ('PENDING_PAYMENT', 'PREPARING', 'READY_FOR_PICKUP', 'PICKED_UP')))""", nativeQuery = true)
    int closeRiderJobs();
}
