package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.GigcoinTopupRequest;
import com.wegotcha.backend.domain.TopupStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface GigcoinTopupRequestRepository extends JpaRepository<GigcoinTopupRequest, Long> {
    Optional<GigcoinTopupRequest> findById(Long id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM GigcoinTopupRequest t WHERE t.id = :id")
    Optional<GigcoinTopupRequest> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT t FROM GigcoinTopupRequest t WHERE t.user.id = :userId ORDER BY t.createdAt DESC, t.id DESC")
    List<GigcoinTopupRequest> findByUserIdOrderByCreatedAtDesc(@Param("userId") Long userId, Pageable pageable);

    @Query("SELECT t FROM GigcoinTopupRequest t WHERE (:status = 'ALL' OR t.status = :status) ORDER BY t.createdAt DESC, t.id DESC")
    Page<GigcoinTopupRequest> findByStatus(@Param("status") TopupStatus status, Pageable pageable);

    @Query("SELECT COUNT(t) > 0 FROM GigcoinTopupRequest t WHERE LOWER(t.referenceNumber) = LOWER(:referenceNumber) AND t.status IN :statuses")
    boolean existsByReferenceNumberAndStatusIn(@Param("referenceNumber") String referenceNumber,
                                               @Param("statuses") List<TopupStatus> statuses);

    long countByStatus(TopupStatus status);
    long countByStatusAndCreatedAtBefore(TopupStatus status, java.time.LocalDateTime before);

    boolean existsByUserIdAndStatus(Long userId, TopupStatus status);
}
