package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.OwedFee;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface OwedFeeRepository extends JpaRepository<OwedFee, Long> {
    List<OwedFee> findByUserIdOrderByIdAsc(Long userId);
    void deleteByJobId(Long jobId);

    @Query("SELECT COALESCE(SUM(f.amount), 0) FROM OwedFee f WHERE f.userId = :userId")
    long sumByUserId(@Param("userId") Long userId);
}
