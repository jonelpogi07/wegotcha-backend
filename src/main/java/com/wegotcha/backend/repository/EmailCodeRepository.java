package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.EmailCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

public interface EmailCodeRepository extends JpaRepository<EmailCode, Long> {
    Optional<EmailCode> findFirstByEmailOrderByIdDesc(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM EmailCode c WHERE c.id = (SELECT MAX(x.id) FROM EmailCode x WHERE x.email = :email)")
    Optional<EmailCode> findLatestForUpdate(@Param("email") String email);

    long countByEmailAndCreatedAtAfter(String email, LocalDateTime after);

    long countByCreatedAtAfter(LocalDateTime after);

    @Transactional
    @Modifying
    @Query("DELETE FROM EmailCode c WHERE c.createdAt < :before")
    void deleteOlderThan(@Param("before") LocalDateTime before);
}
