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
    List<PhotoUpload> findByUserId(Long userId);
    boolean existsByPublicId(String publicId);

    /** Deleted accounts that still have photos: in our records, on a gig or on a review. */
    @Query("""
            SELECT u.id FROM User u WHERE u.enabled = false AND u.email LIKE 'deleted-%@deleted.invalid' AND (
                EXISTS (SELECT p.id FROM PhotoUpload p WHERE p.userId = u.id)
                OR EXISTS (SELECT j.id FROM JobPost j WHERE j.poster = u AND j.images IS NOT EMPTY)
                OR EXISTS (SELECT r.id FROM Review r WHERE r.reviewer = u AND r.photos IS NOT NULL))
            """)
    List<Long> findDeletedAccountsWithPhotos();
}
