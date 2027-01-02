package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.RiderDrop;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

public interface RiderDropRepository extends JpaRepository<RiderDrop, Long> {
    boolean existsByUserIdAndOrderId(Long userId, Long orderId);

    @Query("SELECT d.orderId FROM RiderDrop d WHERE d.userId = :userId AND d.droppedAt > :since")
    Set<Long> orderIdsDroppedBy(@Param("userId") Long userId, @Param("since") LocalDateTime since);

    @Query("SELECT d.userId FROM RiderDrop d WHERE d.orderId = :orderId")
    Set<Long> ridersWhoDropped(@Param("orderId") Long orderId);

    /** Newest first. */
    List<RiderDrop> findByUserIdAndCountsTrueAndDroppedAtAfterOrderByDroppedAtDesc(Long userId, LocalDateTime since);
}
