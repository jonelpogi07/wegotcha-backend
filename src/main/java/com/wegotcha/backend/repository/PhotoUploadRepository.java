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

    /** Erased accounts with photo files still to delete. */
    @Query("SELECT DISTINCT p.userId FROM PhotoUpload p WHERE p.userId IN (SELECT u.id FROM User u WHERE u.dataErasedAt IS NOT NULL)")
    List<Long> findErasedAccountsWithPhotos();

    /** Any place, of anyone, that still shows or needs this photo. Payment proofs and report evidence count too. */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM users WHERE profile_image = :url OR gcash_qr_url = :url)
                OR EXISTS (SELECT 1 FROM job_post_images WHERE images = :url)
                OR EXISTS (SELECT 1 FROM reviews WHERE :url = ANY(photos))
                OR EXISTS (SELECT 1 FROM merchants WHERE banner_image = :url)
                OR EXISTS (SELECT 1 FROM merchant_products WHERE image = :url)
                OR EXISTS (SELECT 1 FROM service_providers WHERE thumbnail_image = :url)
                OR EXISTS (SELECT 1 FROM service_packages WHERE image = :url)
                OR EXISTS (SELECT 1 FROM gigster_services WHERE image = :url OR :url = ANY(photos))
                OR EXISTS (SELECT 1 FROM properties WHERE thumbnail_image = :url)
                OR EXISTS (SELECT 1 FROM property_photos WHERE photo_url = :url)
                OR EXISTS (SELECT 1 FROM room_type_photos WHERE photo_url = :url)
                OR EXISTS (SELECT 1 FROM partner_riders WHERE valid_id_url = :url)
                OR EXISTS (SELECT 1 FROM merchant_orders WHERE :url IN (proof_url, first_proof_url, not_there_photo_url, pickup_photo_url))
                OR EXISTS (SELECT 1 FROM stay_bookings WHERE payment_proof_url = :url)
                OR EXISTS (SELECT 1 FROM gigcoin_topup_requests WHERE proof_url = :url)
                OR EXISTS (SELECT 1 FROM appeal_evidence WHERE url = :url)
                OR EXISTS (SELECT 1 FROM reports WHERE :url = ANY(chat_photos))
                OR EXISTS (SELECT 1 FROM system_settings WHERE :url IN (gcash_qr_url, display_qr_url))
            """, nativeQuery = true)
    boolean isInUse(@Param("url") String url);
}
