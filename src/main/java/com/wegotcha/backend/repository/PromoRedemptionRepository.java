package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.PromoRedemption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PromoRedemptionRepository extends JpaRepository<PromoRedemption, Long> {
    boolean existsByPromoIdAndUserId(Long promoId, Long userId);

    List<PromoRedemption> findByUserId(Long userId);
}
