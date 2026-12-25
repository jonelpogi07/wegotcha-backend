package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    boolean existsByUserIdAndEventKey(Long userId, String eventKey);
    boolean existsByUserIdAndEventKeyStartingWithAndCreatedAtAfter(Long userId, String prefix, LocalDateTime after);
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

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :at WHERE n.user.id = :userId AND n.readAt IS NULL")
    int markAllRead(@Param("userId") Long userId, @Param("at") LocalDateTime at);
}
