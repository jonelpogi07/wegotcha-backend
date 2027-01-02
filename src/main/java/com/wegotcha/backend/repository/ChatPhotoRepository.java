package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.ChatPhoto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ChatPhotoRepository extends JpaRepository<ChatPhoto, Long> {
    /** Held until the transaction ends, so two sends cannot both count the same free place. */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtext('chat-photos'))", nativeQuery = true)
    int lockReservations();

    Optional<ChatPhoto> findByUserIdAndClientKey(Long userId, String clientKey);
    List<ChatPhoto> findByUserIdOrderByIdAsc(Long userId);
    List<ChatPhoto> findByMessageIdIsNullAndCreatedAtBefore(LocalDateTime before);
    List<ChatPhoto> findByThreadIdAndDeletedAtIsNullAndMessageIdIsNotNull(Long threadId);

    @Query("SELECT DISTINCT p.threadId FROM ChatPhoto p WHERE p.deletedAt IS NULL AND p.messageId IS NOT NULL")
    List<Long> findThreadIdsWithPhotos();
    long countByUserIdAndThreadIdAndCreatedAtGreaterThanEqual(Long userId, Long threadId, LocalDateTime since);
    long countByUserIdAndCreatedAtGreaterThanEqual(Long userId, LocalDateTime since);
    long countByCreatedAtGreaterThanEqual(LocalDateTime since);

    @Query("SELECT p.url FROM ChatPhoto p WHERE p.url IN :urls AND p.deletedAt IS NULL")
    List<String> findUrlsStillThere(@Param("urls") java.util.Collection<String> urls);

    @Query("SELECT p.messageId FROM ChatPhoto p WHERE p.id = :id")
    Long messageIdOf(@Param("id") Long id);

    /** False once another try took the row over or already saved its message. */
    @Query("SELECT COUNT(p) > 0 FROM ChatPhoto p WHERE p.id = :id AND p.createdAt = :createdAt AND p.messageId IS NULL")
    boolean isUnsent(@Param("id") Long id, @Param("createdAt") LocalDateTime createdAt);

    @Modifying @Transactional
    @Query("DELETE FROM ChatPhoto p WHERE p.id = :id AND p.createdAt = :createdAt AND p.messageId IS NULL")
    int deleteUnsent(@Param("id") Long id, @Param("createdAt") LocalDateTime createdAt);

    @Modifying @Transactional
    @Query("UPDATE ChatPhoto p SET p.messageId = :messageId, p.url = :url WHERE p.id = :id AND p.messageId IS NULL")
    int attach(@Param("id") Long id, @Param("messageId") Long messageId, @Param("url") String url);
}
