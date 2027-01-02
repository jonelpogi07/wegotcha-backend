package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.PhotoUpload;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PhotoUploadRepository extends JpaRepository<PhotoUpload, Long> {
    /** Held until the transaction ends, so two uploads cannot both count the same free place. */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtext('photo-uploads-' || CAST(:userId AS text)))", nativeQuery = true)
    int lockReservations(@Param("userId") Long userId);

    long countByUserIdAndKindAndCreatedAtGreaterThanEqual(Long userId, PhotoUpload.Kind kind, LocalDateTime since);
    Optional<PhotoUpload> findFirstByUserIdAndUrl(Long userId, String url);
    List<PhotoUpload> findByUserIdAndUrlInAndDeletedAtIsNull(Long userId, Collection<String> urls);
    List<PhotoUpload> findByUserIdAndKindAndCreatedAtBeforeAndUrlIsNotNullAndDeletedAtIsNull(Long userId, PhotoUpload.Kind kind, LocalDateTime before);
}
