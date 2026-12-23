package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.PartnerRider;
import com.wegotcha.backend.domain.PartnerRiderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PartnerRiderRepository extends JpaRepository<PartnerRider, Long> {
    Optional<PartnerRider> findByUserId(Long userId);
    Page<PartnerRider> findByStatus(PartnerRiderStatus status, Pageable pageable);

    long countByStatus(PartnerRiderStatus status);
    /** Approved, available riders whose last pin falls in the box; the caller narrows by real distance. */
    @Query("SELECT r FROM PartnerRider r JOIN FETCH r.user WHERE r.status = com.wegotcha.backend.domain.PartnerRiderStatus.APPROVED "
            + "AND r.isAvailable = true AND r.lastLat BETWEEN :minLat AND :maxLat AND r.lastLng BETWEEN :minLng AND :maxLng")
    List<PartnerRider> findAvailableInBox(@Param("minLat") double minLat, @Param("maxLat") double maxLat,
                                          @Param("minLng") double minLng, @Param("maxLng") double maxLng);

    /** Approved riders who switched availability on, wherever they are. */
    List<PartnerRider> findByStatusAndIsAvailableTrue(PartnerRiderStatus status);

    /** Riders with a known location; the service filters by distance. */
    List<PartnerRider> findByStatusAndLastLatIsNotNullAndLastLngIsNotNull(PartnerRiderStatus status);
}
