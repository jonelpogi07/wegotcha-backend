package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.GigCoinTransaction;
import com.wegotcha.backend.domain.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface GigCoinTransactionRepository extends JpaRepository<GigCoinTransaction, Long> {
    List<GigCoinTransaction> findByUserIdOrderByCreatedAtAsc(Long userId);
    boolean existsByUserIdAndTypeAndAmountGreaterThan(Long userId, TransactionType type, Integer amount);
    Page<GigCoinTransaction> findByUserId(Long userId, Pageable pageable);
    List<GigCoinTransaction> findByJobIdAndTypeIn(Long jobId, java.util.Collection<TransactionType> types);

    /** Total Gig Coins taken by one kind of deduction, as a positive number. */
    @Query("SELECT COALESCE(SUM(-t.amount), 0) FROM GigCoinTransaction t WHERE t.type = :type AND t.amount < 0")
    Long sumChargedByType(@Param("type") TransactionType type);
}
