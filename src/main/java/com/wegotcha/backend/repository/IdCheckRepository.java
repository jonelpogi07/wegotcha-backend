package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.IdCheck;
import com.wegotcha.backend.domain.IdCheckStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface IdCheckRepository extends JpaRepository<IdCheck, Long> {
    Optional<IdCheck> findFirstByUserIdOrderByIdDesc(Long userId);
    List<IdCheck> findByUserId(Long userId);
    long countByStatus(IdCheckStatus status);
    long countByStatusAndCreatedAtBefore(IdCheckStatus status, LocalDateTime before);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM IdCheck c WHERE c.id = :id")
    Optional<IdCheck> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = "user")
    Page<IdCheck> findByStatus(IdCheckStatus status, Pageable pageable);

    @Query("SELECT COUNT(c) > 0 FROM IdCheck c WHERE c.idCode = :idCode AND c.user.id <> :userId "
            + "AND c.status = com.wegotcha.backend.domain.IdCheckStatus.APPROVED AND c.accountDeletedAt IS NULL")
    boolean usedOnAnotherAccount(@Param("idCode") String idCode, @Param("userId") Long userId);

    /** Other accounts, deleted ones included, with the same ID or the same name and birth date. */
    @Query("SELECT c FROM IdCheck c JOIN FETCH c.user WHERE c.user.id <> :userId "
            + "AND c.status <> com.wegotcha.backend.domain.IdCheckStatus.REJECTED "
            + "AND (c.idCode = :idCode OR c.personCode = :personCode) ORDER BY c.id DESC")
    List<IdCheck> findMatches(@Param("userId") Long userId, @Param("idCode") String idCode, @Param("personCode") String personCode);

    @EntityGraph(attributePaths = "user")
    List<IdCheck> findTop50ByStatusAndCreatedAtBefore(IdCheckStatus status, LocalDateTime before);

    List<IdCheck> findTop50ByStatusNotAndIdPhotoIsNotNull(IdCheckStatus status);

    @Modifying @Transactional
    @Query("UPDATE IdCheck c SET c.idPhoto = null, c.selfiePhoto = null WHERE c.id = :id")
    void clearPhotos(@Param("id") Long id);

    /** Guarded by the status, so a decision made at the same moment wins. */
    @Modifying @Transactional
    @Query("UPDATE IdCheck c SET c.status = com.wegotcha.backend.domain.IdCheckStatus.REJECTED, c.reason = :reason, "
            + "c.idNumber = null, c.birthDate = null, c.idCode = null, c.personCode = null "
            + "WHERE c.id = :id AND c.status = com.wegotcha.backend.domain.IdCheckStatus.PENDING")
    int expire(@Param("id") Long id, @Param("reason") String reason);

    @Modifying @Transactional
    @Query("DELETE FROM IdCheck c WHERE c.accountDeletedAt < :before AND c.idPhoto IS NULL")
    int deleteOldRecords(@Param("before") LocalDateTime before);
}
