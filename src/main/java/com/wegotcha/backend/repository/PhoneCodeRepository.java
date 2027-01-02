package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.PhoneCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PhoneCodeRepository extends JpaRepository<PhoneCode, Long> {
    Optional<PhoneCode> findByUserIdAndCodeIsNotNull(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PhoneCode p WHERE p.user.id = :userId AND p.code IS NOT NULL")
    Optional<PhoneCode> findOpenForUpdate(@Param("userId") Long userId);

    long countByUserIdAndCreatedAtAfter(Long userId, LocalDateTime after);

    /** Not sent yet first, oldest at the top. */
    @Query("SELECT p FROM PhoneCode p JOIN FETCH p.user u WHERE p.code IS NOT NULL AND u.enabled = true "
            + "AND (p.sentAt IS NULL OR p.sentAt > :after) ORDER BY CASE WHEN p.sentAt IS NULL THEN 0 ELSE 1 END, p.id")
    List<PhoneCode> findOpen(@Param("after") LocalDateTime after, Pageable page);

    @Query("SELECT COUNT(p) FROM PhoneCode p WHERE p.code IS NOT NULL AND p.sentAt IS NULL AND p.user.enabled = true")
    long countToSend();

    void deleteByUserId(Long userId);
}
