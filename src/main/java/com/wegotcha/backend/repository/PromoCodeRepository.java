package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.PromoCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PromoCodeRepository extends JpaRepository<PromoCode, Long> {
    /** Locked, so two people cannot take the last use together. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PromoCode p WHERE p.code = :code")
    Optional<PromoCode> findForUse(@Param("code") String code);

    boolean existsByCode(String code);

    Page<PromoCode> findAllByOrderByIdDesc(Pageable page);
}
