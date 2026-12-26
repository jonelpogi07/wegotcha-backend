package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.BusinessKind;
import com.wegotcha.backend.domain.Favorite;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface FavoriteRepository extends JpaRepository<Favorite, Long> {
    List<Favorite> findByUserIdOrderByIdDesc(Long userId);

    long countByUserId(Long userId);

    /** Two quick taps save once. */
    @Modifying
    @Query(nativeQuery = true, value = "INSERT INTO favorites (user_id, kind, business_id, created_at) VALUES (:userId, :kind, :businessId, :now) " +
            "ON CONFLICT (user_id, kind, business_id) DO NOTHING")
    void add(@Param("userId") Long userId, @Param("kind") String kind, @Param("businessId") Long businessId, @Param("now") LocalDateTime now);

    void deleteByUserIdAndKindAndBusinessId(Long userId, BusinessKind kind, Long businessId);

    void deleteByUserId(Long userId);
}
