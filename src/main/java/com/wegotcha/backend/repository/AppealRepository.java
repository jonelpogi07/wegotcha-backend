package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Appeal;
import com.wegotcha.backend.domain.AppealStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AppealRepository extends JpaRepository<Appeal, Long> {
    Optional<Appeal> findByReportId(Long reportId);

    long countByStatus(AppealStatus status);

    boolean existsByAppellantIdAndStatus(Long appellantId, AppealStatus status);
}